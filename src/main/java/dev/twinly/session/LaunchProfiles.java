package dev.twinly.session;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import com.google.gson.reflect.TypeToken;
import dev.twinly.TwinlyClient;
import dev.twinly.L10n;
import dev.twinly.account.Account;
import dev.twinly.account.AccountStore;
import dev.twinly.ui.Notifications;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import net.minecraft.client.multiplayer.ServerData;
import org.jspecify.annotations.Nullable;

/**
 * Saved line-ups "these accounts on these servers", launched with one click or when the game
 * starts. Stored in {@code <gameDir>/twinly/profiles.json}. Client thread only.
 */
public final class LaunchProfiles {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final List<Profile> PROFILES = new ArrayList<>();
	private static boolean autoStarted;

	/** One account on one server. The account is referenced by id, so renames don't break it. */
	public record Entry(String accountId, String serverName, String serverIp, @Nullable SessionAuto auto) {
		public Entry(String accountId, String serverName, String serverIp) {
			this(accountId, serverName, serverIp, null);
		}
	}

	public static final class Profile {
		public String name;
		public List<Entry> entries;
		/** Launch once when the game reaches the main menu. At most one profile has it. */
		public boolean autoStart;

		Profile(String name, List<Entry> entries) {
			this.name = name;
			this.entries = entries;
		}

		/** "3 accounts · mc.a.net, mc.b.net". */
		public String summary() {
			List<String> ips = entries.stream().map(Entry::serverIp).distinct().toList();
			String servers = ips.size() <= 2 ? String.join(", ", ips) : L10n.t("twinly.profiles.more_servers", ips.get(0), ips.size() - 1);
			return L10n.accounts(entries.size()) + " · " + servers;
		}
	}

	private LaunchProfiles() {}

	public static List<Profile> all() {
		return Collections.unmodifiableList(PROFILES);
	}

	/** What a profile made from the current sessions would contain (accounts online right now). */
	public static List<Entry> currentLineUp() {
		List<Entry> list = new ArrayList<>();
		for (Session s : SessionManager.sessions()) {
			ServerData d = s.serverData;
			if (s.closed || d == null) continue;
			list.add(new Entry(s.account.id, d.name, d.ip, SessionAuto.copyOrNull(s.auto)));
		}
		return list;
	}

	/** Saves the current line-up under {@code name}, replacing a profile with the same name. */
	public static @Nullable Profile saveCurrent(String name) {
		List<Entry> entries = currentLineUp();
		if (entries.isEmpty() || name.isBlank()) return null;
		Profile p = new Profile(name.strip(), entries);
		PROFILES.removeIf(old -> {
			if (!old.name.equalsIgnoreCase(p.name)) return false;
			p.autoStart = old.autoStart;
			return true;
		});
		PROFILES.add(p);
		save();
		return p;
	}

	public static void remove(Profile p) {
		if (PROFILES.remove(p)) save();
	}

	/** Makes {@code p} the one profile started with the game, or turns that off. */
	public static void setAutoStart(Profile p, boolean on) {
		for (Profile other : PROFILES) other.autoStart = false;
		p.autoStart = on;
		save();
	}

	/**
	 * Connects every account of the profile that isn't online yet. The usual pause between
	 * logins ({@code connectDelayMs}) applies. Returns how many connections were started.
	 */
	public static int launch(Profile p) {
		int started = 0, missing = 0;
		for (Entry e : p.entries) {
			Account account = AccountStore.byId(e.accountId);
			if (account == null) {
				missing++;
				continue;
			}
			if (SessionManager.sessionOf(account) != null) continue;
			String err = SessionConnector.connect(account, new ServerData(e.serverName != null ? e.serverName : e.serverIp, e.serverIp, ServerData.Type.OTHER), e.auto());
			if (err != null) Notifications.push(Notifications.Kind.DANGER, L10n.t("twinly.notify.account_failed", account.name), err);
			else started++;
		}
		if (missing > 0) {
			Notifications.push(Notifications.Kind.WARN, L10n.t("twinly.profiles.missing", p.name, L10n.accounts(missing)), L10n.t("twinly.profiles.missing_sub"));
		}
		if (started > 0) Notifications.push(Notifications.Kind.INFO, p.name, L10n.t("twinly.notify.connecting_count", L10n.accounts(started)));
		return started;
	}

	/** Main menu reached: start the auto-start profile, once per game run. */
	public static void onMainMenu() {
		if (autoStarted) return;
		autoStarted = true;
		for (Profile p : PROFILES) {
			if (p.autoStart) {
				launch(p);
				return;
			}
		}
	}

	private static Path file() {
		return TwinlyClient.dataDir().resolve("profiles.json");
	}

	public static void load() {
		PROFILES.clear();
		Path f = file();
		if (!Files.exists(f)) return;
		try {
			List<Profile> read = GSON.fromJson(Files.readString(f, StandardCharsets.UTF_8), new TypeToken<List<Profile>>() {}.getType());
			if (read == null) return;
			for (Profile p : read) {
				// Hand-edited file: drop what can't work instead of failing later.
				if (p == null || p.name == null || p.entries == null) continue;
				p.entries = new ArrayList<>(p.entries.stream()
					.filter(e -> e != null && e.accountId() != null && e.serverIp() != null)
					.map(e -> {
						if (e.auto() != null) e.auto().clamp();
						return e;
					})
					.toList());
				if (!p.entries.isEmpty()) PROFILES.add(p);
			}
		} catch (IOException | JsonParseException e) {
			TwinlyClient.LOGGER.error("Failed to read {}", f, e);
		}
	}

	private static void save() {
		Path f = file();
		try {
			Files.createDirectories(f.getParent());
			Path tmp = f.resolveSibling("profiles.json.tmp");
			Files.writeString(tmp, GSON.toJson(PROFILES), StandardCharsets.UTF_8);
			Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
		} catch (IOException e) {
			TwinlyClient.LOGGER.error("Failed to save launch profiles", e);
		}
	}
}
