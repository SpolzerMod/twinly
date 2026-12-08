package dev.twinly.session;

import dev.twinly.TwinlyClient;
import dev.twinly.TwinlyConfig;
import dev.twinly.L10n;
import dev.twinly.account.Account;
import dev.twinly.account.AccountAuth;
import dev.twinly.net.Proxies;
import java.net.InetSocketAddress;
import java.util.Optional;
import java.util.concurrent.CompletionException;
import net.minecraft.client.Minecraft;
import net.minecraft.client.User;
import net.minecraft.client.multiplayer.ClientHandshakePacketListenerImpl;
import net.minecraft.client.multiplayer.LevelLoadTracker;
import net.minecraft.client.multiplayer.ProfileKeyPairManager;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ResolvedServerAddress;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.client.multiplayer.resolver.ServerNameResolver;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.login.LoginProtocols;
import net.minecraft.network.protocol.login.ServerboundHelloPacket;
import net.minecraft.server.network.EventLoopGroupHolder;
import org.jspecify.annotations.Nullable;

/** Opens a background connection for an account, the way ConnectScreen does for the main one. */
public final class SessionConnector {
	private static long nextConnectAt;

	private SessionConnector() {}

	/** Returns an error message, or null if the connection was started. */
	public static String connect(Account account, ServerData server) {
		return connect(account, server, null);
	}

	/** Returns an error message, or null if the connection was started. */
	public static String connect(Account account, ServerData server, @Nullable SessionAuto auto) {
		Minecraft mc = Minecraft.getInstance();
		if (mc.isLocalServer()) return L10n.t("twinly.error.multiplayer_only");
		if (SessionManager.sessionOf(account) != null) return L10n.t("twinly.error.already_online", account.name);

		User placeholder = new User(account.name, account.uuid, "0", Optional.empty(), Optional.empty());
		ServerData data = new ServerData(server.name, server.ip, server.type());
		data.copyFrom(server);
		Session session = SessionManager.create(account, placeholder, ProfileKeyPairManager.EMPTY_KEY_MANAGER, data, true);
		if (auto != null) session.auto.copyFrom(auto);
		session.statusMessage = L10n.c("twinly.connect.preparing");

		long now = System.currentTimeMillis();
		long startAt = Math.max(now, nextConnectAt);
		nextConnectAt = startAt + TwinlyConfig.get().connectDelayMs;
		long delay = startAt - now;

		Thread thread = new Thread(() -> run(session, account, data, delay), "Twinly connector #" + session.id);
		thread.setDaemon(true);
		thread.start();
		return null;
	}

	private static void run(Session session, Account account, ServerData server, long delay) {
		Minecraft mc = Minecraft.getInstance();
		try {
			if (delay > 0) {
				session.statusMessage = L10n.c("twinly.connect.queued", delay / 1000 + 1);
				Thread.sleep(delay);
			}
			if (session.closed) return;

			session.statusMessage = L10n.c("twinly.connect.logging_in");
			AccountAuth.Credentials creds;
			try {
				creds = AccountAuth.credentials(account).join();
			} catch (CompletionException e) {
				throw e.getCause() instanceof Exception ex ? ex : e;
			}
			session.user = creds.user();
			session.keys = creds.keys();
			session.ctx.user = creds.user();
			session.ctx.keys = creds.keys();

			session.statusMessage = L10n.c("twinly.connect.resolving");
			ServerAddress address = ServerAddress.parseString(server.ip);
			Optional<InetSocketAddress> resolved = ServerNameResolver.DEFAULT.resolveAddress(address).map(ResolvedServerAddress::asInetSocketAddress);
			if (resolved.isEmpty()) throw new IllegalStateException(L10n.t("twinly.error.server_not_found", server.ip));
			InetSocketAddress inet = resolved.get();

			session.statusMessage = L10n.c("twinly.connect.connecting");
			Connection connection = new Connection(PacketFlow.CLIENTBOUND);
			Proxies.bind(connection, account);
			Connection.connect(inet, EventLoopGroupHolder.remote(mc.options.useNativeTransport()), connection).syncUninterruptibly();
			if (session.closed) {
				connection.disconnect(L10n.c("twinly.disconnect.cancelled"));
				return;
			}
			session.connection = connection;
			connection.initiateServerboundPlayConnection(
				inet.getHostName(),
				inet.getPort(),
				LoginProtocols.SERVERBOUND,
				LoginProtocols.CLIENTBOUND,
				new ClientHandshakePacketListenerImpl(
					connection, mc, server, null, false, null,
					status -> session.statusMessage = status,
					new LevelLoadTracker(),
					null
				),
				false
			);
			connection.send(new ServerboundHelloPacket(creds.user().getName(), creds.user().getProfileId()));
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		} catch (Exception e) {
			TwinlyClient.LOGGER.warn("Background connection for {} failed", account.name, e);
			String msg = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
			mc.execute(() -> SessionManager.onConnectFailed(session, msg));
		}
	}
}
