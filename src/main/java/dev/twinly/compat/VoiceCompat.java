package dev.twinly.compat;

import dev.twinly.TwinlyClient;
import dev.twinly.session.Session;
import dev.twinly.session.SessionManager;
import java.lang.reflect.Method;
import java.util.Set;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PacketSender;
import net.fabricmc.fabric.impl.networking.client.ClientNetworkingImpl;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.jspecify.annotations.Nullable;

/**
 * Simple Voice Chat and Plasmo Voice: voice only for the account on screen, reconnected for the
 * new one on every switch. All through reflection, neither mod is required.
 */
final class VoiceCompat {
	private static final long SVC_FALLBACK_DELAY_MS = 550L;

	private static boolean svcChecked;
	private static boolean svcReady;
	private static @Nullable Method svcManagerInstance;
	private static @Nullable Method svcOnJoinWorld;
	private static @Nullable Method svcAuthenticate;
	private static @Nullable Method svcGetClient;
	private static @Nullable Method svcGetConnection;
	private static @Nullable Object svcCompatInstance;
	private static @Nullable Method svcEmitDisconnected;

	private static boolean pvChecked;
	private static boolean pvReady;
	private static @Nullable Method pvOnServerDisconnect;
	private static @Nullable Object pvInstance;

	/** Back on a session whose SVC secret the server still has: it may not send a new one, so we reuse the old. */
	private static @Nullable Session svcFallbackSession;
	private static @Nullable ClientPacketListener svcFallbackListener;
	private static @Nullable Object svcFallbackSecret;
	private static long svcFallbackAt;

	static final CompatModule MODULE = new CompatModule() {
		@Override
		public Set<String> namespaces() {
			return Set.of("voicechat", "plasmo");
		}

		@Override
		public boolean onPayload(@Nullable Session s, ClientPacketListener listener,
				ClientPlayNetworking.PlayPayloadHandler<?> handler, CustomPacketPayload payload, boolean background) {
			if ("plasmo".equals(payload.type().id().getNamespace())) {
				if (s != null) onPlasmoPayload(s, listener, handler, payload);
				return background;
			}
			if (background) return true;
			if (s != null && "secret".equals(payload.type().id().getPath())) onSvcSecret(s, listener, payload);
			return false;
		}

		@Override
		public void beforeSwitch(@Nullable Session prev, Session target) {
			onSwitchAway();
		}

		@Override
		public void afterSwitch(Session target) {
			onSwitchTo(target);
		}

		@Override
		public void tick() {
			VoiceCompat.tick();
		}

		@Override
		public void onSessionClosed(Session s) {
			VoiceCompat.onSessionClosed(s);
		}

		@Override
		public void onForegroundDisconnect() {
			onSwitchAway();
		}
	};

	private VoiceCompat() {}

	static void onSvcSecret(Session s, ClientPacketListener listener, CustomPacketPayload payload) {
		ModCompat.State st = ModCompat.state(s);
		st.resetIfListenerChanged(listener);
		st.svcSecret = payload;
		if (svcFallbackSession == s) clearSvcFallback();
	}

	static void onPlasmoPayload(Session s, ClientPacketListener listener, ClientPlayNetworking.PlayPayloadHandler<?> handler, CustomPacketPayload payload) {
		ModCompat.State st = ModCompat.state(s);
		st.resetIfListenerChanged(listener);
		// The server's first plasmo:voice/v2 packet is PlayerInfoRequestPacket; saving it lets us
		// re-run the handshake whenever the player switches to this session.
		if (st.pvInitPayload == null) {
			st.pvHandler = handler;
			st.pvInitPayload = payload;
		}
	}

	static void onSwitchAway() {
		clearSvcFallback();
		if (ensureSvc()) {
			try {
				svcEmitDisconnected.invoke(svcCompatInstance);
			} catch (Throwable t) {
				TwinlyClient.LOGGER.warn("Failed to disconnect Simple Voice Chat on switch", t);
			}
		}
		if (ensurePv()) {
			try {
				pvOnServerDisconnect.invoke(pvInstance);
			} catch (Throwable t) {
				TwinlyClient.LOGGER.warn("Failed to disconnect Plasmo Voice on switch", t);
			}
		}
	}

	static void onSwitchTo(Session target) {
		ClientPacketListener tl = target.listener();
		if (tl == null) return;
		ModCompat.State st = ModCompat.state(target);
		if (st.listener != tl) st.resetIfListenerChanged(tl);

		if (ensureSvc()) {
			try {
				Object mgr = svcManagerInstance.invoke(null);
				if (mgr != null) {
					svcOnJoinWorld.invoke(mgr);
					if (st.svcSecret != null) {
						svcFallbackSession = target;
						svcFallbackListener = tl;
						svcFallbackSecret = st.svcSecret;
						svcFallbackAt = System.currentTimeMillis() + SVC_FALLBACK_DELAY_MS;
					}
				}
			} catch (Throwable t) {
				TwinlyClient.LOGGER.warn("Failed to reconnect Simple Voice Chat for {}", target.name(), t);
			}
		}

		if (ensurePv() && st.pvHandler != null && st.pvInitPayload != null) {
			try {
				replayPayload(tl, st.pvHandler, st.pvInitPayload);
			} catch (Throwable t) {
				TwinlyClient.LOGGER.warn("Failed to reconnect Plasmo Voice for {}", target.name(), t);
			}
		}
	}

	static void tick() {
		Session s = svcFallbackSession;
		if (s == null || System.currentTimeMillis() < svcFallbackAt) return;
		ClientPacketListener expectedListener = svcFallbackListener;
		Object secret = svcFallbackSecret;
		clearSvcFallback();
		if (s != SessionManager.active() || s.closed || s.listener() != expectedListener || secret == null) return;
		if (!ensureSvc()) return;
		try {
			Object client = svcGetClient.invoke(null);
			if (client == null) return;
			// server ignored RequestSecretPacket (it still had our secret), use the cached one
			if (svcGetConnection.invoke(client) != null) return;
			Object mgr = svcManagerInstance.invoke(null);
			if (mgr != null) svcAuthenticate.invoke(mgr, secret);
		} catch (Throwable t) {
			TwinlyClient.LOGGER.warn("Failed Simple Voice Chat cached-secret reconnect for {}", s.name(), t);
		}
	}

	static void onSessionClosed(Session s) {
		if (svcFallbackSession == s) clearSvcFallback();
	}

	private static void clearSvcFallback() {
		svcFallbackSession = null;
		svcFallbackListener = null;
		svcFallbackSecret = null;
		svcFallbackAt = 0;
	}

	@SuppressWarnings({"rawtypes", "unchecked"})
	static void replayPayload(ClientPacketListener listener, ClientPlayNetworking.PlayPayloadHandler handler, CustomPacketPayload payload) {
		Minecraft mc = Minecraft.getInstance();
		PacketSender sender = ClientNetworkingImpl.getAddon(listener);
		ClientPlayNetworking.Context ctx = new ClientPlayNetworking.Context() {
			@Override
			public Minecraft client() {
				return mc;
			}

			@Override
			public LocalPlayer player() {
				return mc.player;
			}

			@Override
			public PacketSender responseSender() {
				return sender;
			}
		};
		handler.receive(payload, ctx);
	}

	private static boolean ensureSvc() {
		if (svcChecked) return svcReady;
		svcChecked = true;
		if (!FabricLoader.getInstance().isModLoaded("voicechat")) return false;
		try {
			Class<?> mgrCls = Class.forName("de.maxhenkel.voicechat.voice.client.ClientManager");
			Class<?> secretCls = Class.forName("de.maxhenkel.voicechat.net.SecretPacket");
			Class<?> clientCls = Class.forName("de.maxhenkel.voicechat.voice.client.ClientVoicechat");
			Class<?> compatCls = Class.forName("de.maxhenkel.voicechat.intercompatibility.ClientCompatibilityManager");

			svcManagerInstance = mgrCls.getMethod("instance");
			svcOnJoinWorld = mgrCls.getDeclaredMethod("onJoinWorld");
			svcOnJoinWorld.setAccessible(true);
			svcAuthenticate = mgrCls.getDeclaredMethod("authenticate", secretCls);
			svcAuthenticate.setAccessible(true);
			svcGetClient = mgrCls.getMethod("getClient");
			svcGetConnection = clientCls.getMethod("getConnection");
			svcCompatInstance = compatCls.getField("INSTANCE").get(null);
			svcEmitDisconnected = compatCls.getMethod("emitDisconnectedEvent");
			svcReady = svcCompatInstance != null;
		} catch (Throwable t) {
			TwinlyClient.LOGGER.warn("Simple Voice Chat compat unavailable", t);
			svcReady = false;
		}
		return svcReady;
	}

	private static boolean ensurePv() {
		if (pvChecked) return pvReady;
		pvChecked = true;
		if (!FabricLoader.getInstance().isModLoaded("plasmovoice")) return false;
		try {
			Class<?> modCls = Class.forName("su.plo.voice.client.ModVoiceClient");
			pvInstance = modCls.getField("INSTANCE").get(null);
			pvOnServerDisconnect = modCls.getDeclaredMethod("onServerDisconnect");
			pvOnServerDisconnect.setAccessible(true);
			pvReady = pvInstance != null;
		} catch (Throwable t) {
			TwinlyClient.LOGGER.warn("Plasmo Voice compat unavailable", t);
			pvReady = false;
		}
		return pvReady;
	}
}
