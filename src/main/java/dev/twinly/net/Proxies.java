package dev.twinly.net;

import dev.twinly.TwinlyConfig;
import dev.twinly.account.Account;
import dev.twinly.account.AccountStore;
import io.netty.channel.ChannelPipeline;
import io.netty.handler.ssl.SslContext;
import io.netty.handler.ssl.SslContextBuilder;
import io.netty.handler.ssl.SslHandler;
import java.net.InetSocketAddress;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import javax.net.ssl.SSLException;
import javax.net.ssl.SSLParameters;
import net.minecraft.client.Minecraft;
import net.minecraft.network.Connection;
import org.jspecify.annotations.Nullable;

/**
 * Picks the proxy for each outgoing game connection. Background sessions bind their account
 * before connecting; anything else (the vanilla connect screen, server list pings) belongs to the
 * account currently on screen. Proxies are per account, never per session: a reconnect or
 * a second session for the same account always goes the same way.
 */
public final class Proxies {
	private record Route(ProxySpec proxy, InetSocketAddress target) {}

	private static final Map<Connection, Account> BOUND = Collections.synchronizedMap(new WeakHashMap<>());
	private static final Map<Connection, Route> ROUTES = Collections.synchronizedMap(new WeakHashMap<>());
	private static @Nullable SslContext tlsContext;
	private static final ThreadLocal<Boolean> ROUTING = ThreadLocal.withInitial(() -> false);

	private Proxies() {}

	public static void bind(Connection connection, Account account) {
		BOUND.put(connection, account);
	}

	/**
	 * The proxy an account goes through, or null for a direct connection. A broken proxy string
	 * throws instead of quietly connecting directly and leaking the real address.
	 */
	public static @Nullable ProxySpec effective(@Nullable Account account) {
		Account.ProxyMode mode = account != null ? account.proxyMode : Account.ProxyMode.GLOBAL;
		return switch (mode) {
			case NONE -> null;
			case CUSTOM -> ProxySpec.parse(account.proxy);
			case GLOBAL -> ProxySpec.parse(TwinlyConfig.get().proxy);
		};
	}

	private static @Nullable Account onScreenAccount() {
		var user = Minecraft.getInstance().getUser();
		for (Account a : AccountStore.all()) {
			if (a.uuid.equals(user.getProfileId())) return a;
		}
		Account launcher = AccountStore.launcher();
		return launcher.uuid.equals(user.getProfileId()) ? launcher : null;
	}

	/** Called at the start of {@code Connection.connect}; returns the proxy address to dial, or null. */
	public static @Nullable InetSocketAddress route(Connection connection, InetSocketAddress target) {
		if (ROUTING.get()) return null;
		Account account = BOUND.remove(connection);
		ProxySpec proxy;
		try {
			proxy = effective(account != null ? account : onScreenAccount());
		} catch (IllegalArgumentException e) {
			throw new IllegalStateException("Invalid proxy settings", e);
		}
		if (proxy == null) return null;
		ROUTES.put(connection, new Route(proxy, target));
		return new InetSocketAddress(proxy.host(), proxy.port());
	}

	public static void enter() {
		ROUTING.set(true);
	}

	public static void exit() {
		ROUTING.set(false);
	}

	/** Called when the connection builds its pipeline. */
	public static void install(Connection connection, ChannelPipeline pipeline) {
		Route r = ROUTES.remove(connection);
		if (r == null) return;
		pipeline.addFirst("twinly_proxy", new ProxyHandler(r.proxy, r.target));
		if (r.proxy.type() == ProxySpec.Type.HTTPS) {
			SslHandler tls = tls().newHandler(pipeline.channel().alloc(), r.proxy.host(), r.proxy.port());
			SSLParameters params = tls.engine().getSSLParameters();
			params.setEndpointIdentificationAlgorithm("HTTPS");
			tls.engine().setSSLParameters(params);
			pipeline.addFirst("twinly_proxy_tls", tls);
		}
	}

	private static synchronized SslContext tls() {
		if (tlsContext == null) {
			try {
				tlsContext = SslContextBuilder.forClient().build();
			} catch (SSLException e) {
				throw new IllegalStateException("TLS for the proxy is unavailable", e);
			}
		}
		return tlsContext;
	}
}
