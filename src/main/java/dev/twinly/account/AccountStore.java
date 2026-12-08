package dev.twinly.account;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.twinly.TwinlyClient;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.GeneralSecurityException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.User;
import org.jspecify.annotations.Nullable;

/** Persists accounts to {@code <gameDir>/twinly/accounts.json}; logins are encrypted by {@link SecretBox}. */
public final class AccountStore {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final List<Account> ACCOUNTS = new ArrayList<>();
	private static @Nullable Account launcher;
	private static AccountAuth.@Nullable Credentials launcherCredentials;
	/**
	 * Logins we could not decrypt (accounts.json copied from another PC or Windows user), by
	 * account id. Written back untouched so going back to the right user still works.
	 */
	private static final Map<String, String> UNREADABLE = new HashMap<>();
	private static final Map<String, String> UNREADABLE_PROXY = new HashMap<>();
	/** Proxy settings of accounts we don't own (the launcher one), by {@link #externalKey}. */
	private static final Map<String, JsonObject> EXTERNAL = new HashMap<>();

	private AccountStore() {}

	public static Path file() {
		return TwinlyClient.dataDir().resolve("accounts.json");
	}

	private static String externalKey(Account a) {
		return a.type == Account.Type.LAUNCHER ? "launcher:" + a.uuid : a.id;
	}

	private static void applyExternal(Account a) {
		JsonObject o = EXTERNAL.get(externalKey(a));
		if (o != null) readProxy(o, a);
	}

	private static void readProxy(JsonObject o, Account a) {
		try {
			if (o.has("proxyMode")) a.proxyMode = Account.ProxyMode.valueOf(o.get("proxyMode").getAsString());
		} catch (IllegalArgumentException ignored) {
		}
		if (o.has("proxySecret")) {
			String sealed = o.get("proxySecret").getAsString();
			String plain = SecretBox.open(sealed);
			// cant read it on this machine: better no connection than a direct one
			if (plain != null) {
				a.proxy = plain;
			} else {
				a.proxy = "?";
				UNREADABLE_PROXY.put(a.id, sealed);
			}
		}
	}

	private static boolean writeProxy(JsonObject o, Account a) {
		if (a.proxyMode != Account.ProxyMode.GLOBAL) o.addProperty("proxyMode", a.proxyMode.name());
		if (a.proxy.isEmpty()) return true;
		if (a.proxy.equals("?") && UNREADABLE_PROXY.containsKey(a.id)) {
			o.addProperty("proxySecret", UNREADABLE_PROXY.get(a.id));
			return true;
		}
		try {
			o.addProperty("proxySecret", SecretBox.seal(a.proxy));
			return true;
		} catch (GeneralSecurityException | IOException e) {
			TwinlyClient.LOGGER.error("Could not encrypt the proxy of {}, accounts not saved", a.name, e);
			return false;
		}
	}

	/** The account the game was launched with. Always present; only its proxy is saved. */
	public static Account launcher() {
		if (launcher == null) {
			Minecraft mc = Minecraft.getInstance();
			User user = mc.getUser();
			launcher = new Account("launcher", Account.Type.LAUNCHER, user.getName(), user.getProfileId());
			launcherCredentials = new AccountAuth.Credentials(user, mc.getProfileKeyPairManager());
			applyExternal(launcher);
		}
		return launcher;
	}

	/** Login of the launcher account, captured on the client thread (Minecraft#user is swapped per session). */
	static AccountAuth.Credentials launcherCredentials() {
		launcher();
		return java.util.Objects.requireNonNull(launcherCredentials);
	}

	public static List<Account> all() {
		List<Account> list = new ArrayList<>();
		list.add(launcher());
		for (Account a : ACCOUNTS) {
			if (!a.uuid.equals(launcher().uuid)) list.add(a);
		}
		return Collections.unmodifiableList(list);
	}

	public static @Nullable Account byId(String id) {
		if ("launcher".equals(id)) return launcher();
		for (Account a : ACCOUNTS) if (a.id.equals(id)) return a;
		return null;
	}

	public static synchronized void addOrUpdate(Account account) {
		ACCOUNTS.removeIf(a -> a.uuid.equals(account.uuid) && a.type == account.type);
		ACCOUNTS.add(account);
		save();
	}

	public static synchronized void remove(Account account) {
		ACCOUNTS.remove(account);
		save();
	}

	public static synchronized void load() {
		ACCOUNTS.clear();
		UNREADABLE.clear();
		UNREADABLE_PROXY.clear();
		Path file = file();
		if (!Files.exists(file)) return;
		boolean plainOnDisk = false;
		try {
			JsonObject root = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
			for (JsonElement el : root.getAsJsonArray("accounts")) {
				JsonObject o = el.getAsJsonObject();
				Account a = new Account(
					o.get("id").getAsString(),
					Account.Type.valueOf(o.get("type").getAsString()),
					o.get("name").getAsString(),
					UUID.fromString(o.get("uuid").getAsString())
				);
				if (o.has("secret")) {
					String sealed = o.get("secret").getAsString();
					String plain = SecretBox.open(sealed);
					if (plain != null) a.auth = JsonParser.parseString(plain).getAsJsonObject();
					else UNREADABLE.put(a.id, sealed);
				} else if (o.has("auth")) {
					// Written by an older Twinly in plain text: re-saved encrypted below.
					a.auth = o.getAsJsonObject("auth");
					plainOnDisk = true;
				}
				if (o.has("addedAt")) a.addedAt = o.get("addedAt").getAsLong();
				if (o.has("lastUsedAt")) a.lastUsedAt = o.get("lastUsedAt").getAsLong();
				readProxy(o, a);
				if (a.type != Account.Type.LAUNCHER) ACCOUNTS.add(a);
			}
			EXTERNAL.clear();
			if (root.has("external")) {
				for (Map.Entry<String, JsonElement> e : root.getAsJsonObject("external").entrySet()) {
					if (e.getValue().isJsonObject()) EXTERNAL.put(e.getKey(), e.getValue().getAsJsonObject());
				}
			}
			if (launcher != null) applyExternal(launcher);
		} catch (Exception e) {
			TwinlyClient.LOGGER.error("Failed to read accounts file {}", file, e);
			return;
		}
		if (plainOnDisk) save();
	}

	public static synchronized void save() {
		JsonArray arr = new JsonArray();
		for (Account a : ACCOUNTS) {
			JsonObject o = new JsonObject();
			o.addProperty("id", a.id);
			o.addProperty("type", a.type.name());
			o.addProperty("name", a.name);
			o.addProperty("uuid", a.uuid.toString());
			o.addProperty("addedAt", a.addedAt);
			o.addProperty("lastUsedAt", a.lastUsedAt);
			if (a.auth != null) {
				try {
					o.addProperty("secret", SecretBox.seal(a.auth.toString()));
				} catch (GeneralSecurityException | IOException e) {
					// Never fall back to plain text, and never drop a login: keep the old file.
					TwinlyClient.LOGGER.error("Could not encrypt the login of {}, accounts not saved", a.name, e);
					return;
				}
			} else if (UNREADABLE.containsKey(a.id)) {
				o.addProperty("secret", UNREADABLE.get(a.id));
			}
			if (!writeProxy(o, a)) return;
			arr.add(o);
		}
		JsonObject root = new JsonObject();
		root.addProperty("version", 2);
		root.add("accounts", arr);
		List<Account> external = launcher != null ? List.of(launcher) : List.of();
		for (Account a : external) {
			if (a.proxyMode == Account.ProxyMode.GLOBAL && a.proxy.isEmpty()) {
				EXTERNAL.remove(externalKey(a));
				continue;
			}
			JsonObject o = new JsonObject();
			if (!writeProxy(o, a)) return;
			EXTERNAL.put(externalKey(a), o);
		}
		if (!EXTERNAL.isEmpty()) {
			JsonObject ext = new JsonObject();
			EXTERNAL.forEach(ext::add);
			root.add("external", ext);
		}
		try {
			Path file = file();
			Files.createDirectories(file.getParent());
			Path tmp = file.resolveSibling("accounts.json.tmp");
			Files.writeString(tmp, GSON.toJson(root), StandardCharsets.UTF_8);
			Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
		} catch (IOException e) {
			TwinlyClient.LOGGER.error("Failed to save accounts", e);
		}
	}
}
