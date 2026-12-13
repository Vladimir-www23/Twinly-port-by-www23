package dev.twinly.account;

import com.mojang.authlib.minecraft.UserApiService;
import com.mojang.authlib.services.MinecraftServicesDiscoveryService;
import dev.twinly.TwinlyClient;
import dev.twinly.L10n;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import net.lenni0451.commons.httpclient.HttpClient;
import net.minecraft.util.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.User;
import net.minecraft.client.multiplayer.ProfileKeyPairManager;
import net.minecraft.core.UUIDUtil;
import net.raphimc.minecraftauth.MinecraftAuth;
import net.raphimc.minecraftauth.java.JavaAuthManager;
import net.raphimc.minecraftauth.java.model.MinecraftProfile;
import net.raphimc.minecraftauth.java.model.MinecraftToken;
import net.raphimc.minecraftauth.msa.model.MsaDeviceCode;
import net.raphimc.minecraftauth.msa.service.impl.DeviceCodeMsaAuthService;

/**
 * Login and token refresh. Microsoft login uses the device-code flow: the user signs in on
 * microsoft.com in their own browser, Twinly never sees the password.
 */
public final class AccountAuth {
	private AccountAuth() {}

	/** Everything a session needs to log in as an account. */
	public record Credentials(User user, ProfileKeyPairManager keys) {}

	private static HttpClient http() {
		return MinecraftAuth.createHttpClient("Twinly/" + TwinlyClient.version());
	}

	/** Handle for a running device-code login, so the UI can cancel it. */
	public static final class DeviceLogin {
		public final CompletableFuture<Account> result = new CompletableFuture<>();
		private final AtomicReference<Thread> thread = new AtomicReference<>();

		public void cancel() {
			result.cancel(false);
			Thread t = thread.get();
			if (t != null) t.interrupt();
		}
	}

	public static DeviceLogin loginMicrosoft(Consumer<MsaDeviceCode> onCode) {
		DeviceLogin login = new DeviceLogin();
		Thread t = new Thread(() -> {
			try {
				JavaAuthManager manager = JavaAuthManager.create(http()).login(DeviceCodeMsaAuthService::new, onCode);
				MinecraftProfile profile = manager.getMinecraftProfile().getUpToDate();
				manager.getMinecraftToken().getUpToDate();
				Account account = new Account(UUID.randomUUID().toString(), Account.Type.MICROSOFT, profile.getName(), profile.getId());
				account.auth = JavaAuthManager.toJson(manager);
				AccountStore.addOrUpdate(account);
				login.result.complete(account);
			} catch (Throwable e) {
				if (!login.result.isCancelled()) {
					TwinlyClient.LOGGER.warn("Microsoft login failed", e);
					login.result.completeExceptionally(e);
				}
			}
		}, "Twinly Microsoft login");
		t.setDaemon(true);
		login.thread.set(t);
		t.start();
		return login;
	}

	public static Account createOffline(String name) {
		Account account = new Account(UUID.randomUUID().toString(), Account.Type.OFFLINE, name, UUIDUtil.createOfflinePlayerUUID(name));
		AccountStore.addOrUpdate(account);
		return account;
	}

	/** Resolves fresh credentials for an account off the main thread. */
	public static CompletableFuture<Credentials> credentials(Account account) {
		return switch (account.type) {
			case LAUNCHER -> CompletableFuture.completedFuture(AccountStore.launcherCredentials(account));
			case OFFLINE -> CompletableFuture.completedFuture(new Credentials(
				new User(account.name, account.uuid, "0", Optional.empty(), Optional.empty()),
				ProfileKeyPairManager.EMPTY_KEY_MANAGER
			));
			case MICROSOFT -> CompletableFuture.supplyAsync(() -> {
				// Two servers can request the same saved account while a refresh token is rotating.
				synchronized (account) {
					return refreshMicrosoft(account);
				}
			}, Util.nonCriticalIoPool());
		};
	}

	private static ProfileKeyPairManager keys(User user, String token) {
		Minecraft mc = Minecraft.getInstance();
		UserApiService api = MinecraftServicesDiscoveryService.create(mc.proxy).createUserApiService(token);
		return ProfileKeyPairManager.create(api, user, mc.gameDirectory.toPath().resolve("profilekeys"));
	}

	private static Credentials refreshMicrosoft(Account account) {
		if (account.auth == null) throw new IllegalStateException(L10n.t("twinly.error.no_saved_login"));
		try {
			JavaAuthManager manager = JavaAuthManager.fromJson(http(), account.auth);
			MinecraftToken token = manager.getMinecraftToken().getUpToDate();
			MinecraftProfile profile = manager.getMinecraftProfile().getUpToDate();
			account.name = profile.getName();
			account.uuid = profile.getId();
			account.auth = JavaAuthManager.toJson(manager);
			account.lastUsedAt = System.currentTimeMillis();
			AccountStore.save();

			User user = new User(profile.getName(), profile.getId(), token.getToken(), Optional.empty(), Optional.empty());
			return new Credentials(user, keys(user, token.getToken()));
		} catch (Exception e) {
			throw new IllegalStateException(L10n.t("twinly.error.ms_refresh", e.getMessage()), e);
		}
	}
}
