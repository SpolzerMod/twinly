package dev.twinly.session;

import dev.twinly.TwinlyClient;
import dev.twinly.TwinlyConfig;
import dev.twinly.L10n;
import dev.twinly.account.Account;
import dev.twinly.account.AccountStore;
import dev.twinly.compat.ModCompat;
import dev.twinly.ui.Notifications;
import dev.twinly.ui.SessionAlerts;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.User;
import net.minecraft.client.gui.components.BossHealthOverlay;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.gui.components.PlayerTabOverlay;
import net.minecraft.client.gui.screens.DeathScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl;
import net.minecraft.client.multiplayer.ClientHandshakePacketListenerImpl;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.ProfileKeyPairManager;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.player.ClientInput;
import net.minecraft.client.player.KeyboardInput;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.SectionPos;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketListener;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ServerboundClientTickEndPacket;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.CreativeModeTabs;
import org.jspecify.annotations.Nullable;

/** Manages all sessions and swaps their state into Minecraft on the client thread. */
public final class SessionManager {
	public static final int BACKGROUND_VIEW_DISTANCE = 2;

	private static final List<Session> SESSIONS = new CopyOnWriteArrayList<>();
	private static final Session.Context FOREGROUND = new Session.Context();
	private static final ClientInput IDLE_INPUT = new ClientInput();
	/** Connections of closed sessions; late disconnect callbacks from these must be ignored. */
	private static final Set<Connection> RETIRED = Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));

	private static @Nullable Session active;
	private static @Nullable Session current;
	private static @Nullable User launcherUser;
	private static @Nullable ProfileKeyPairManager launcherKeys;
	private static long backgroundNanos;

	private SessionManager() {}

	public static List<Session> sessions() {
		return SESSIONS;
	}

	public static @Nullable Session active() {
		return active;
	}

	public static long backgroundNanos() {
		return backgroundNanos;
	}

	public static void addBackgroundNanos(long nanos) {
		backgroundNanos += nanos;
	}

	public static boolean inBackground() {
		return current != null;
	}

	public static @Nullable Session current() {
		return current;
	}

	public static @Nullable Session byConnection(@Nullable Connection connection) {
		if (connection == null) return null;
		for (Session s : SESSIONS) {
			if (s.connection == connection) return s;
		}
		return null;
	}

	public static @Nullable Session byListener(PacketListener listener) {
		if (listener instanceof ClientCommonPacketListenerImpl l) return byConnection(l.connection);
		if (listener instanceof ClientHandshakePacketListenerImpl l) return byConnection(l.connection);
		return null;
	}

	public static boolean isBackground(@Nullable Session s) {
		return s != null && s != active && !s.closed;
	}

	public static boolean isRetired(@Nullable Connection connection) {
		return connection != null && RETIRED.contains(connection);
	}

	public static int liveCount() {
		int n = 0;
		for (Session s : SESSIONS) {
			if (!s.closed) n++;
		}
		return n;
	}

	public static @Nullable Session sessionOf(Account account) {
		for (Session s : SESSIONS) {
			if (!s.closed && s.user.getProfileId().equals(account.uuid)) return s;
		}
		return null;
	}

	public static int reconnectIn(Session s) {
		return ReconnectQueue.secondsUntil(s);
	}

	public static String accounts(int n) {
		return L10n.accounts(n);
	}

	private static void retire(Session s) {
		Connection c = s.connection;
		if (c != null) RETIRED.add(c);
	}

	static void drop(Session s) {
		ReconnectQueue.cancel(s);
		ModCompat.onSessionClosed(s);
		retire(s);
		SESSIONS.remove(s);
	}

	private static void rememberLauncher(Minecraft mc) {
		if (launcherUser == null && active == null && current == null) {
			launcherUser = mc.getUser();
			launcherKeys = mc.getProfileKeyPairManager();
		}
	}

	public static void runIn(Session s, Runnable task) {
		if (current == s || s == active) {
			task.run();
			return;
		}
		if (current != null) {
			TwinlyClient.LOGGER.warn("Nested background context {} inside {}", s.id, current.id);
			task.run();
			return;
		}
		Minecraft mc = Minecraft.getInstance();
		FOREGROUND.capture(mc);
		s.ctx.apply(mc);
		current = s;
		try {
			task.run();
		} finally {
			s.ctx.capture(mc);
			s.ctx.screen = null;
			current = null;
			FOREGROUND.apply(mc);
			LocalPlayer p = s.ctx.player;
			if (p != null && p.input != IDLE_INPUT) p.input = IDLE_INPUT;
		}
	}

	static Session create(Account account, User user, ProfileKeyPairManager keys, @Nullable ServerData server, boolean managed) {
		Minecraft mc = Minecraft.getInstance();
		rememberLauncher(mc);
		Session s = new Session(account, user, keys, server, managed);
		s.ctx.user = user;
		s.ctx.keys = keys;
		s.ctx.chat = new ChatComponent(mc);
		s.ctx.tabList = new PlayerTabOverlay(mc, mc.gui);
		s.ctx.bossOverlay = new BossHealthOverlay(mc);
		SESSIONS.add(s);
		return s;
	}

	public static void adoptForeground(ClientPacketListener listener) {
		if (inBackground()) return;
		Connection connection = listener.getConnection();
		if (byConnection(connection) != null) return;
		pruneClosed(true);
		Minecraft mc = Minecraft.getInstance();
		rememberLauncher(mc);
		Account account = AccountStore.all().stream()
			.filter(a -> a.uuid.equals(mc.getUser().getProfileId()))
			.findFirst().orElse(AccountStore.launcher());
		Session s = create(account, mc.getUser(), mc.getProfileKeyPairManager(), mc.getCurrentServer(), false);
		s.ctx.chat = mc.gui.chat;
		s.ctx.tabList = mc.gui.tabList;
		s.ctx.bossOverlay = mc.gui.bossOverlay;
		s.connection = connection;
		ServerPacks.adopt(s, connection);
		active = s;
		ModCompat.onAdoptForeground(s, listener);
		SessionAutomation.onLogin(s);
		SessionAlerts.joined(s);
	}

	public static void onBackgroundLogin() {
		Session s = current;
		if (s == null) return;
		s.reconnectAttempt = 0;
		SessionAutomation.onLogin(s);
		SessionAlerts.joined(s);
	}

	public static boolean markSearchDirty() {
		Session s = current;
		if (s == null) return false;
		s.searchDirty = true;
		return true;
	}

	public static void tickBackground() {
		if (current != null) return;
		BackgroundWatch.tickPings();
		ReconnectQueue.tick();
		ServerPacks.tick();
		ModCompat.tick();
		Session front = active;
		if (front != null && !front.closed) {
			Minecraft mc = Minecraft.getInstance();
			if (mc.player != null && mc.level != null && mc.gameMode != null) {
				boolean dead = mc.player.isDeadOrDying();
				if (dead && !front.wasDead) SessionAutomation.onDeath(front);
				front.wasDead = dead;
				SessionAutomation.tick(front, mc);
			}
		}
		for (Session s : SESSIONS) {
			if (s == active || s.closed || s.connection == null) continue;
			long start = System.nanoTime();
			try {
				runIn(s, () -> tickOne(s));
			} catch (Throwable t) {
				crashed(s, t);
			}
			long spent = System.nanoTime() - start;
			s.recordTick(spent);
			backgroundNanos += spent;
		}
	}

	public static void crashed(Session s, Throwable t) {
		for (Throwable c = t; c != null; c = c.getCause()) {
			if (c instanceof OutOfMemoryError oom) throw oom;
		}
		TwinlyClient.LOGGER.error("Session {} ({}) crashed, disconnecting it", s.name(), s.serverAddress(), t);
		if (s.closed) return;
		closeSession(s, L10n.c("twinly.disconnect.client_error", t.getClass().getSimpleName()));
		SessionAlerts.crashed(s);
	}

	private static void tickOne(Session s) {
		Minecraft mc = Minecraft.getInstance();
		Connection c = s.connection;
		if (c == null) return;
		if (!c.isConnected()) {
			c.handleDisconnection();
			return;
		}
		if (mc.gameMode == null || mc.level == null || mc.player == null) {
			c.tick();
			return;
		}
		mc.gameMode.tick();
		ClientLevel level = mc.level;
		LocalPlayer player = mc.player;
		if (s.closed || level == null || player == null) return;
		Entity root = player.getRootVehicle();
		if (level.hasChunk(SectionPos.blockToSectionCoord(root.getBlockX()), SectionPos.blockToSectionCoord(root.getBlockZ()))) {
			level.guardEntityTick(level::tickNonPassenger, root);
		}
		SessionAutomation.tick(s, mc);
		ClientPacketListener l = mc.getConnection();
		if (l != null) l.send(ServerboundClientTickEndPacket.INSTANCE);
		BackgroundWatch.watchDeath(s, player);
	}

	static void onConnectFailed(Session s, String msg) {
		if (s.closed) return;
		markClosed(s, Component.literal(msg));
		SessionAlerts.connectFailed(s, msg);
		ReconnectQueue.schedule(s);
	}

	public static boolean switchTo(Session target) {
		Minecraft mc = Minecraft.getInstance();
		if (current != null || target == active || target.closed) return false;
		if (target.ctx.player == null || target.ctx.level == null || target.ctx.gameMode == null) return false;
		if (mc.getSingleplayerServer() != null) {
			Notifications.push(Notifications.Kind.INFO, L10n.t("twinly.notify.leave_singleplayer"), L10n.t("twinly.notify.leave_singleplayer_sub"));
			return false;
		}

		Session prev = active;
		Screen menu = prev == null && mc.level == null ? mc.screen : null;
		if (prev != null && !prev.closed) {
			SessionAutomation.onSwitchAway(prev, mc);
			if (mc.player != null && mc.player.containerMenu != mc.player.inventoryMenu) mc.player.closeContainer();
			mc.setScreen(null);
			KeyMapping.releaseAll();
			prev.ctx.capture(mc);
			prev.ctx.screen = null;
			if (prev.ctx.player != null) prev.ctx.player.input = IDLE_INPUT;
			prev.wasDead = prev.ctx.player != null && prev.ctx.player.isDeadOrDying();
			prev.unreadChat = 0;
		}
		ModCompat.beforeSwitch(prev, target);

		active = target;
		target.ctx.screen = null;
		target.ctx.apply(mc);
		if (menu != null) menu.removed();
		mc.updateLevelInEngines(target.ctx.level);
		mc.setCameraEntity(target.ctx.player);
		LocalPlayer player = target.ctx.player;
		player.input = new KeyboardInput(mc.options);
		target.ctx.clearWorld();
		target.unreadChat = 0;
		target.account.lastUsedAt = System.currentTimeMillis();

		ModCompat.afterSwitch(target);
		ClientPacketListener tl = target.listener();
		if (tl != null) {
			target.deferred.replay(tl);
			tl.broadcastClientInformation(mc.options.buildPlayerInformation());
			mc.options.setServerRenderDistance(tl.serverChunkRadius);
			if (target.searchDirty && mc.level != null) {
				target.searchDirty = false;
				var book = player.getRecipeBook();
				book.rebuildCollections();
				tl.searchTrees().updateRecipes(book, mc.level);
				tl.searchTrees().updateCreativeTags(List.copyOf(CreativeModeTabs.searchTab().getDisplayItems()));
			}
		}
		ServerPacks.onSwitch(prev, target);
		if (prev != null && !prev.closed) {
			ClientPacketListener pl = prev.listener();
			if (pl != null) pl.broadcastClientInformation(backgroundInfo(mc.options.buildPlayerInformation()));
		}

		Screen pending = target.pendingScreen;
		target.pendingScreen = null;
		if (player.isDeadOrDying()) {
			mc.setScreen(new DeathScreen(null, mc.level != null && mc.level.getLevelData().isHardcore(), player));
		} else if (pending != null && !(pending instanceof DeathScreen)) {
			mc.setScreen(pending);
		}
		if (mc.screen == null) mc.mouseHandler.grabMouse();
		Notifications.switched(target);
		return true;
	}

	public static void cycle(int dir) {
		List<Session> playable = new ArrayList<>();
		for (Session s : SESSIONS) {
			if (s == active || s.isPlayable()) playable.add(s);
		}
		if (playable.size() < 2) {
			Notifications.push(Notifications.Kind.INFO, L10n.t("twinly.notify.nowhere_to_switch"), L10n.t("twinly.notify.nowhere_to_switch_sub"));
			return;
		}
		int idx = Math.max(0, playable.indexOf(active));
		switchTo(playable.get(Math.floorMod(idx + dir, playable.size())));
	}

	public static boolean switchToSlot(int slot) {
		List<Session> live = SESSIONS.stream().filter(s -> !s.closed).toList();
		if (slot >= live.size()) {
			if (live.size() > 1) {
				Notifications.push(Notifications.Kind.INFO, L10n.t("twinly.notify.no_slot", slot + 1),
					L10n.t("twinly.notify.no_slot_sub", L10n.accounts(live.size())));
			}
			return false;
		}
		Session s = live.get(slot);
		if (s == active) return false;
		if (switchTo(s)) return true;
		if (!s.isPlayable()) {
			Notifications.push(Notifications.Kind.INFO, L10n.t("twinly.notify.not_ready", s.name(), s.status().label().toLowerCase()),
				L10n.t("twinly.notify.not_ready_sub"));
		}
		return false;
	}

	public static ClientInformation backgroundInfo(ClientInformation ci) {
		return new ClientInformation(
			ci.language(), BACKGROUND_VIEW_DISTANCE, ci.chatVisibility(), ci.chatColors(),
			ci.modelCustomisation(), ci.mainHand(), ci.textFilteringEnabled(), ci.allowsListing(), ci.particleStatus()
		);
	}

	public static void closeSession(Session s, Component reason) {
		if (s.closed) return;
		if (s == active) {
			Session next = firstPlayableExcept(s);
			if (next == null) {
				Minecraft.getInstance().disconnectFromWorld(reason);
				return;
			}
			s.closed = true;
			active = null;
			switchTo(next);
		}
		markClosed(s, reason);
		Connection c = s.connection;
		if (c != null) c.disconnect(reason);
		cleanup(s);
	}

	private static void markClosed(Session s, Component reason) {
		s.closed = true;
		s.disconnectReason = reason;
	}

	/** Returns true if vanilla disconnect handling should be skipped. */
	public static boolean onDisconnected(Session s, Component reason) {
		if (s.closed) return true;
		if (s != active) {
			markClosed(s, reason);
			SessionAlerts.disconnected(s, reason);
			cleanup(s);
			ReconnectQueue.schedule(s);
			return true;
		}
		Session next = firstPlayableExcept(s);
		s.closed = true;
		active = null;
		if (next == null) {
			markClosed(s, reason);
			SessionAlerts.disconnected(s, reason);
			return false;
		}
		ClientPacketListener l = s.listener();
		switchTo(next);
		if (l != null) l.close();
		markClosed(s, reason);
		SessionAlerts.disconnected(s, reason);
		ReconnectQueue.schedule(s);
		return true;
	}

	public static void onForegroundDisconnect() {
		if (inBackground()) return;
		Minecraft mc = Minecraft.getInstance();
		Session leaving = active;
		active = null;
		ServerPacks.onWorldClosed();
		ModCompat.onForegroundDisconnect();
		if (leaving != null && !leaving.closed) {
			markClosed(leaving, L10n.c("twinly.disconnect.left"));
		}
		if (leaving != null) {
			leaving.ctx.clearWorld();
			leaving.deferred.clear();
			leaving.pendingScreen = null;
		}
		if (!TwinlyConfig.get().keepSessions) closeAll(L10n.c("twinly.disconnect.generic"));
		for (Session s : SESSIONS) {
			if (s.closed) {
				ReconnectQueue.cancel(s);
				retire(s);
			}
		}
		SESSIONS.removeIf(s -> s.closed);
		if (leaving != null && launcherUser != null) {
			mc.user = launcherUser;
			mc.profileKeyPairManager = launcherKeys;
		}
		int live = liveCount();
		if (leaving != null && live > 0) {
			Notifications.push(Notifications.Kind.INFO, L10n.t("twinly.notify.still_online", L10n.accounts(live)),
				L10n.t(live == 1 ? "twinly.notify.still_online_one" : "twinly.notify.still_online_many"));
		}
	}

	public static void shutdown() {
		if (inBackground()) return;
		closeAll(L10n.c("twinly.disconnect.game_closed"));
	}

	private static void closeAll(Component reason) {
		for (Session s : SESSIONS) {
			if (s == active || s.closed) continue;
			markClosed(s, reason);
			Connection c = s.connection;
			if (c != null) c.disconnect(reason);
			cleanup(s);
		}
	}

	private static void cleanup(Session s) {
		ClientPacketListener l = s.listener();
		if (l != null && s != active) {
			try {
				l.close();
			} catch (Throwable ignored) {
			}
		}
		s.ctx.clearWorld();
		s.deferred.clear();
		s.pendingScreen = null;
		ModCompat.onSessionClosed(s);
	}

	public static void pruneClosed(boolean all) {
		for (Session s : SESSIONS) {
			if (s.closed && (all || s != active)) {
				ReconnectQueue.cancel(s);
				retire(s);
			}
		}
		SESSIONS.removeIf(s -> s.closed && (all || s != active));
	}

	public static void remove(Session s) {
		if (!s.closed) closeSession(s, L10n.c("twinly.disconnect.user"));
		if (s != active) drop(s);
	}

	private static @Nullable Session firstPlayableExcept(Session except) {
		for (Session s : SESSIONS) {
			if (s != except && !s.closed && s.isPlayable()) return s;
		}
		return null;
	}

	public static void onBackgroundScreen(@Nullable Screen screen) {
		Session s = current;
		if (s == null) return;
		if (screen instanceof DeathScreen) {
			BackgroundWatch.onDeathScreen(s);
			return;
		}
		if (screen == null || SessionScreens.isTransient(screen)) {
			if (screen == null) s.pendingScreen = null;
			return;
		}
		s.pendingScreen = screen;
		if (SessionScreens.needsAttention(screen)) {
			Notifications.push(Notifications.Kind.WARN,
				L10n.t("twinly.notify.action_needed", s.name()),
				L10n.t("twinly.notify.action_needed_sub"));
		}
	}

	public static void onChat(ChatComponent component, Component message) {
		SessionChat.onChat(component, message);
	}

	public static void onPacketHandled(@Nullable Session s) {
		if (s != null) s.recordPacket();
	}

	public static boolean isMention(String text, String name) {
		return SessionChat.isMention(text, name);
	}
}
