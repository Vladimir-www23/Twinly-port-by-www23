package dev.twinly.account;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.twinly.L10n;
import dev.twinly.TwinlyClient;
import dev.twinly.session.Session;
import dev.twinly.session.SessionManager;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.GeneralSecurityException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.User;
import net.minecraft.client.multiplayer.ProfileKeyPairManager;
import org.jspecify.annotations.Nullable;

/** Persists accounts to {@code <gameDir>/twinly/accounts.json}; logins are encrypted by {@link SecretBox}. */
public final class AccountStore {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final List<Account> ACCOUNTS = new ArrayList<>();
	private record LauncherIdentity(Account account, AccountAuth.Credentials credentials) {}
	private static volatile @Nullable LauncherIdentity launcher;
	/**
	 * Logins we could not decrypt (accounts.json copied from another PC or Windows user), by
	 * account id. Written back untouched so going back to the right user still works.
	 */
	private static final Map<String, String> UNREADABLE = new HashMap<>();
	private AccountStore() {}

	public static Path file() {
		return TwinlyClient.dataDir().resolve("accounts.json");
	}

	/** Captures an external account change in the menu, before Twinly swaps any live session in. */
	public static void recordLauncher(User user, ProfileKeyPairManager keys) {
		LauncherIdentity current = launcher;
		if (current != null && current.credentials().user() == user && current.credentials().keys() == keys) return;
		UUID uuid = user.getProfileId();
		Account account = current != null && current.account().uuid.equals(uuid) ? current.account()
			: new Account("launcher:" + uuid, Account.Type.LAUNCHER, user.getName(), uuid);
		account.name = user.getName();
		launcher = new LauncherIdentity(account, new AccountAuth.Credentials(user, keys));
	}

	/** The currently selected launcher/IAS account. Other such accounts are retained by live sessions. */
	public static Account launcher() {
		if (launcher == null) {
			Minecraft mc = Minecraft.getInstance();
			recordLauncher(mc.getUser(), mc.getProfileKeyPairManager());
		}
		return java.util.Objects.requireNonNull(launcher).account();
	}

	static AccountAuth.Credentials launcherCredentials(Account account) {
		launcher();
		LauncherIdentity current = java.util.Objects.requireNonNull(launcher);
		if (current.account().uuid.equals(account.uuid)) return current.credentials();
		Session session = SessionManager.sessionOf(account);
		if (session != null) return new AccountAuth.Credentials(session.user, session.keys);
		throw new IllegalStateException(L10n.t("twinly.error.launcher_unavailable"));
	}

	public static synchronized List<Account> all() {
		Account current = launcher();
		List<Account> accounts = new ArrayList<>();
		Set<UUID> shownProfiles = new HashSet<>();
		accounts.add(current);
		shownProfiles.add(current.uuid);
		for (Account a : ACCOUNTS) {
			if (a.uuid.equals(current.uuid)) continue;
			accounts.add(a);
			shownProfiles.add(a.uuid);
		}
		for (Session session : SessionManager.sessions()) {
			if (!session.closed && session.account.type == Account.Type.LAUNCHER && shownProfiles.add(session.account.uuid)) {
				accounts.add(session.account);
			}
		}
		return List.copyOf(accounts);
	}

	public static synchronized @Nullable Account byId(String id) {
		if ("launcher".equals(id)) return launcher();
		if (id.startsWith("launcher:")) {
			Account current = launcher();
			if (current.id.equals(id)) return current;
			for (Session session : SessionManager.sessions()) {
				if (!session.closed && session.account.id.equals(id)) return session.account;
			}
			return null;
		}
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
				if (a.type != Account.Type.LAUNCHER) ACCOUNTS.add(a);
			}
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
			arr.add(o);
		}
		JsonObject root = new JsonObject();
		root.addProperty("version", 2);
		root.add("accounts", arr);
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
