package dev.twinly.net;

import java.util.Locale;
import org.jspecify.annotations.Nullable;

/**
 * A proxy written as {@code type://user:pass@host:port}. Without a scheme it's SOCKS5,
 * credentials are optional.
 */
public record ProxySpec(Type type, String host, int port, @Nullable String user, @Nullable String pass) {
	/** HTTPS: TLS to the proxy itself, then CONNECT inside it. */
	public enum Type { SOCKS5, SOCKS4, HTTP, HTTPS }

	/** Null for a blank string. Throws {@link IllegalArgumentException} if it can't be read. */
	public static @Nullable ProxySpec parse(@Nullable String text) {
		if (text == null || text.isBlank()) return null;
		String s = text.strip();
		Type type = Type.SOCKS5;
		int scheme = s.indexOf("://");
		if (scheme >= 0) {
			type = switch (s.substring(0, scheme).toLowerCase(Locale.ROOT)) {
				case "socks5", "socks5h", "socks" -> Type.SOCKS5;
				case "socks4", "socks4a" -> Type.SOCKS4;
				case "http" -> Type.HTTP;
				case "https" -> Type.HTTPS;
				default -> throw new IllegalArgumentException("scheme");
			};
			s = s.substring(scheme + 3);
		}
		if (s.endsWith("/")) s = s.substring(0, s.length() - 1);

		String user = null, pass = null;
		int at = s.lastIndexOf('@');
		if (at >= 0) {
			String creds = s.substring(0, at);
			s = s.substring(at + 1);
			int colon = creds.indexOf(':');
			user = colon >= 0 ? creds.substring(0, colon) : creds;
			pass = colon >= 0 ? creds.substring(colon + 1) : "";
			if (user.isEmpty()) user = null;
		}

		String host;
		String portPart = null;
		if (s.startsWith("[")) {
			int end = s.indexOf(']');
			if (end < 0) throw new IllegalArgumentException("host");
			host = s.substring(1, end);
			if (end + 1 < s.length()) {
				if (s.charAt(end + 1) != ':') throw new IllegalArgumentException("host");
				portPart = s.substring(end + 2);
			}
		} else {
			int colon = s.lastIndexOf(':');
			host = colon >= 0 ? s.substring(0, colon) : s;
			if (colon >= 0) portPart = s.substring(colon + 1);
		}
		if (!host.matches("[A-Za-z0-9._:%-]+")) throw new IllegalArgumentException("host");

		int port = switch (type) {
			case HTTP -> 8080;
			case HTTPS -> 443;
			default -> 1080;
		};
		if (portPart != null) {
			try {
				port = Integer.parseInt(portPart);
			} catch (NumberFormatException e) {
				throw new IllegalArgumentException("port");
			}
			if (port < 1 || port > 65535) throw new IllegalArgumentException("port");
		}
		if (type == Type.SOCKS5 && user != null && (user.length() > 255 || pass.length() > 255)) {
			throw new IllegalArgumentException("credentials");
		}
		return new ProxySpec(type, host, port, user, pass);
	}

	/** True if the text is blank or a valid proxy. */
	public static boolean valid(@Nullable String text) {
		try {
			parse(text);
			return true;
		} catch (IllegalArgumentException e) {
			return false;
		}
	}

	/** Short form for the UI, without the password. */
	public String label() {
		String h = host.indexOf(':') >= 0 ? "[" + host + "]" : host;
		return type.name().toLowerCase(Locale.ROOT) + " · " + h + ":" + port;
	}
}
