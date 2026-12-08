package dev.twinly;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import dev.twinly.account.SecretBox;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.jspecify.annotations.Nullable;

/** User settings, stored in {@code <gameDir>/twinly/config.json}. */
public final class TwinlyConfig {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static TwinlyConfig instance = new TwinlyConfig();

	public boolean hud = true;
	public boolean notifications = true;
	public boolean notifyMentions = true;
	public boolean notifyJoin = false;
	public boolean notifyLeave = true;
	public boolean notifyReconnect = true;
	public boolean notifyDeaths = true;
	public boolean notifyPacks = true;
	/** ALT, CTRL, SHIFT or OFF. */
	public String switchModifier = "ALT";
	/** 0..1 of free screen space (0,0 = top-left). */
	public float hudX = 0, hudY = 0;
	public boolean autoReconnect = false;
	public int reconnectDelaySec = 5;
	public int connectDelayMs = 0;
	public boolean keepSessions = true;
	public boolean autoRespawn = false;
	public boolean hudHints = true;
	public boolean antiAfk = false;
	public int antiAfkIntervalSec = 45;
	/** Proxy for every account that doesn't have its own. Kept encrypted on disk. */
	public transient String proxy = "";
	private @Nullable String proxySecret;

	public static TwinlyConfig get() {
		return instance;
	}

	private static Path file() {
		return TwinlyClient.dataDir().resolve("config.json");
	}

	public static void load() {
		try {
			Path f = file();
			if (Files.exists(f)) {
				TwinlyConfig c = GSON.fromJson(Files.readString(f, StandardCharsets.UTF_8), TwinlyConfig.class);
				if (c != null) instance = c;
			}
		} catch (Exception e) {
			TwinlyClient.LOGGER.warn("Failed to read config, using defaults", e);
		}
		if (instance.proxySecret != null) {
			String plain = SecretBox.open(instance.proxySecret);
			// Unreadable here (copied from another PC): keep it broken rather than go direct
			instance.proxy = plain != null ? plain : "?";
		}
		instance.connectDelayMs = Math.max(0, Math.min(instance.connectDelayMs, 300_000));
		instance.reconnectDelaySec = Math.max(3, Math.min(instance.reconnectDelaySec, 120));
		instance.antiAfkIntervalSec = Math.max(5, Math.min(instance.antiAfkIntervalSec, 600));
		instance.hudX = Math.max(0, Math.min(instance.hudX, 1));
		instance.hudY = Math.max(0, Math.min(instance.hudY, 1));
		if (!java.util.List.of("ALT", "CTRL", "SHIFT", "OFF").contains(instance.switchModifier)) instance.switchModifier = "ALT";
		save();
	}

	public static void save() {
		try {
			Path f = file();
			Files.createDirectories(f.getParent());
			if (instance.proxy.isEmpty()) instance.proxySecret = null;
			else if (!instance.proxy.equals("?")) instance.proxySecret = SecretBox.seal(instance.proxy);
			Files.writeString(f, GSON.toJson(instance), StandardCharsets.UTF_8);
		} catch (Exception e) {
			TwinlyClient.LOGGER.warn("Failed to save config", e);
		}
	}
}
