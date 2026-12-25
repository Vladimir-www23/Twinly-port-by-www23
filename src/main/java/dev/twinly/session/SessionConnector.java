package dev.twinly.session;

import dev.twinly.TwinlyClient;
import dev.twinly.L10n;
import dev.twinly.account.Account;
import dev.twinly.account.AccountAuth;
import dev.twinly.compat.FlashbackCompat;
import dev.twinly.ui.Notifications;
import java.net.InetSocketAddress;
import java.util.Optional;
import java.util.concurrent.CompletionException;
import java.util.function.BooleanSupplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.User;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.Screen;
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

/** Starts Twinly background connections and hands interactive logins to Minecraft's ConnectScreen. */
public final class SessionConnector {
	private static boolean preparingForeground;

	private SessionConnector() {}

	/** Starts a connection on the client thread, returning any immediate error. */
	public static String connect(Account account, ServerData server) {
		if (LanWorld.hosting()) {
			if (LanWorld.host() == null) return L10n.t("twinly.mixed.wait");
			LanWorld world = LanWorld.current();
			if (world != null) {
				SessionEndpoint target = SessionEndpoint.of(server.ip);
				if (target.port() == world.port() && ("127.0.0.1".equals(target.host())
						|| "::1".equals(target.host()) || "localhost".equals(target.host()))) {
					return connectLocal(account, world);
				}
			}
		}
		return start(account, server, null);
	}

	/** Join only the actual published LAN endpoint; never start a server or disconnect the host. */
	public static @Nullable String connectLocal(Account account, LanWorld world) {
		if (!world.equals(LanWorld.current())) return L10n.t("twinly.lan.open");
		ServerData server = world.server();
		if (!world.accepts(account)) return L10n.t("twinly.error.already_online", account.name, server.ip);
		return start(account, server, world);
	}

	private static @Nullable String start(Account account, ServerData server, @Nullable LanWorld world) {
		String address = server.ip.strip();
		if (!ServerAddress.isValidAddress(address)) return L10n.t("twinly.error.server_not_found", address);
		if (SessionManager.sessionOf(account, SessionEndpoint.of(address)) != null) {
			return L10n.t("twinly.error.already_online", account.name, server.ip);
		}

		if (FlashbackCompat.recording()) return L10n.t("twinly.notify.flashback_sub");
		User placeholder = new User(account.name, account.uuid, "0", Optional.empty(), Optional.empty());
		ServerData data = serverCopy(server, address);
		Session session = SessionManager.create(account, placeholder, ProfileKeyPairManager.EMPTY_KEY_MANAGER, data, true);
		session.lanWorld = world;
		session.statusMessage = L10n.c("twinly.connect.preparing");

		Thread thread = new Thread(() -> run(session, account, data), "Twinly connector #" + session.id);
		thread.setDaemon(true);
		thread.start();
		return null;
	}

	public static boolean isForegroundBusy() {
		return preparingForeground || SessionManager.isForegroundLoginPending();
	}

	/** The ordinary Minecraft connection flow, with the previous world parked before connecting. */
	public static @Nullable String connectForeground(Account account, ServerData server, Screen returnScreen,
			BooleanSupplier stillRequested) {
		Minecraft mc = Minecraft.getInstance();
		if (LanWorld.hosting()) return L10n.t("twinly.error.multiplayer_only");
		if (isForegroundBusy()) return L10n.t("twinly.error.foreground_busy");
		if (FlashbackCompat.recording()) return L10n.t("twinly.notify.flashback_sub");
		String address = server.ip.strip();
		if (!ServerAddress.isValidAddress(address)) return L10n.t("twinly.error.server_not_found", address);
		SessionEndpoint endpoint = SessionEndpoint.of(address);
		if (SessionManager.sessionOf(account, endpoint) != null) {
			return L10n.t("twinly.error.already_online", account.name, address);
		}
		ServerData data = serverCopy(server, address);
		SessionManager.syncLauncherIdentity(mc);
		preparingForeground = true;
		try {
			AccountAuth.credentials(account).whenComplete((credentials, failure) -> mc.execute(() -> {
				preparingForeground = false;
				if (!stillRequested.getAsBoolean()) return;
				if (failure != null) {
					showForegroundFailure(account, failure);
					return;
				}
				if (SessionManager.sessionOf(account, endpoint) != null) {
					Notifications.push(Notifications.Kind.WARN, L10n.t("twinly.error.already_online", account.name, address), "");
					return;
				}
				if (SessionManager.warnIfRecording()) return;
				Session parked = mc.level != null ? SessionManager.active() : null;
				if (LanWorld.hosting() || (mc.level != null && !SessionManager.parkActive(parked))) {
					Notifications.push(Notifications.Kind.WARN, L10n.t("twinly.error.foreground_park"), "");
					return;
				}
				try {
					SessionManager.beginForegroundLogin(account, credentials, returnScreen, parked);
					ConnectScreen.startConnecting(returnScreen, mc, ServerAddress.parseString(address), data, false, null);
				} catch (RuntimeException e) {
					SessionManager.resumeFailedLogin(mc, SessionManager.cancelForegroundLogin(mc));
					showForegroundFailure(account, e);
				}
			}));
		} catch (RuntimeException e) {
			preparingForeground = false;
			return e.getMessage() != null ? e.getMessage() : L10n.t("twinly.notify.failed");
		}
		return null;
	}

	private static ServerData serverCopy(ServerData server, String address) {
		ServerData data = new ServerData(server.name, address, server.type());
		data.copyFrom(server);
		data.ip = address;
		return data;
	}

	private static void showForegroundFailure(Account account, Throwable failure) {
		TwinlyClient.LOGGER.warn("Foreground connection for {} failed", account.name, failure);
		String reason = failure.getMessage();
		Notifications.push(Notifications.Kind.DANGER, L10n.t("twinly.notify.account_failed", account.name),
			reason != null ? reason : L10n.t("twinly.notify.failed"));
	}

	private static void run(Session session, Account account, ServerData server) {
		Minecraft mc = Minecraft.getInstance();
		Connection unclaimed = null;
		try {
			if (session.closed) return;

			session.statusMessage = L10n.c("twinly.connect.logging_in");
			AccountAuth.Credentials creds;
			try {
				creds = AccountAuth.credentials(account).join();
			} catch (CompletionException e) {
				throw e.getCause() instanceof Exception ex ? ex : e;
			}
			if (session.closed) return;

			session.statusMessage = L10n.c("twinly.connect.resolving");
			LanWorld world = session.lanWorld;
			InetSocketAddress inet;
			if (world != null) {
				// Authentication may have refreshed the profile or outlived the world. Re-check on
				// the client thread before opening TCP. No SRV lookup or external fallback for LAN.
				if (!mc.submit(() -> !session.closed && world.equals(LanWorld.current())
						&& world.acceptsIdentity(creds.user().getName(), creds.user().getProfileId())).join()) {
					throw new IllegalStateException(L10n.t("twinly.lan.expired"));
				}
				inet = new InetSocketAddress("127.0.0.1", world.port());
			} else {
				ServerAddress address = ServerAddress.parseString(server.ip);
				Optional<InetSocketAddress> resolved = ServerNameResolver.DEFAULT.resolveAddress(address).map(ResolvedServerAddress::asInetSocketAddress);
				if (resolved.isEmpty()) throw new IllegalStateException(L10n.t("twinly.error.server_not_found", server.ip));
				inet = resolved.get();
			}

			session.statusMessage = L10n.c("twinly.connect.connecting");
			// Authentication or DNS can outlive the original click. Recheck before starting login.
			if (FlashbackCompat.recording()) {
				mc.execute(() -> SessionManager.onConnectFailed(session, L10n.t("twinly.notify.flashback_sub")));
				return;
			}
			Connection connection = new Connection(PacketFlow.CLIENTBOUND);
			unclaimed = connection;
			var socket = Connection.connect(inet, EventLoopGroupHolder.remote(mc.options.useNativeTransport()), connection).syncUninterruptibly();
			dev.twinly.compat.ViaAccountHooks.background(socket.channel());
			if (session.closed || (world != null && !mc.submit(() -> world.equals(LanWorld.current())).join())) {
				if (!session.closed) mc.execute(() -> SessionManager.onConnectFailed(session, L10n.t("twinly.lan.expired")));
				return;
			}
			if (FlashbackCompat.recording()) {
				mc.execute(() -> SessionManager.onConnectFailed(session, L10n.t("twinly.notify.flashback_sub")));
				return;
			}
			if (!session.attachTransport(connection, creds.user(), creds.keys())) return;
			unclaimed = null; // every error from this point is handled by the client-side close path
			connection.initiateServerboundPlayConnection(
				world == null ? inet.getHostName() : "127.0.0.1",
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

		} catch (Exception e) {
			TwinlyClient.LOGGER.warn("Background connection for {} failed", account.name, e);
			String msg = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
			mc.execute(() -> SessionManager.onConnectFailed(session, msg));
		} finally {
			// Connector owns the socket until publication, even if optional setup or handshake preparation throws.
			if (unclaimed != null) unclaimed.disconnect(L10n.c("twinly.disconnect.cancelled"));
		}
	}
}
