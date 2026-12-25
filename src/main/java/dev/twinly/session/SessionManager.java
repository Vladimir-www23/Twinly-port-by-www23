package dev.twinly.session;

import dev.twinly.compat.FlashbackCompat;
import dev.twinly.compat.JourneyCache;
import dev.twinly.compat.RendererSwapCompat;
import dev.twinly.L10n;
import dev.twinly.TwinlyClient;
import dev.twinly.TwinlyConfig;
import dev.twinly.account.Account;
import dev.twinly.account.AccountAuth;
import dev.twinly.account.AccountStore;
import dev.twinly.compat.ModCompat;
import dev.twinly.diagnostics.SwitchDiagnostics.Kind;
import dev.twinly.diagnostics.SwitchDiagnostics;
import dev.twinly.mixin.MinecraftAccessor;
import dev.twinly.ui.Notifications;
import dev.twinly.ui.SessionAlerts;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.User;
import net.minecraft.client.gui.components.BossHealthOverlay;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.gui.components.PlayerTabOverlay;
import net.minecraft.client.gui.screens.DeathScreen;
import net.minecraft.client.gui.screens.DisconnectedScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl;
import net.minecraft.client.multiplayer.ClientHandshakePacketListenerImpl;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.ProfileKeyPairManager;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.player.ClientInput;
import net.minecraft.client.player.KeyboardInput;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.core.SectionPos;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketListener;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ServerboundClientTickEndPacket;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.CreativeModeTabs;
import org.jspecify.annotations.Nullable;

/** Manages all sessions and swaps their state into Minecraft on the client thread. */
public final class SessionManager {
	public static final int BACKGROUND_VIEW_DISTANCE = 2;

	private static final List<Session> SESSIONS = new CopyOnWriteArrayList<>();
	private static final Session.Context FOREGROUND = new Session.Context();
	private static final ClientInput IDLE_INPUT = new ClientInput();
	/** Connections of closed sessions; late disconnect callbacks from these must be ignored. */
	private static final Set<Connection> RETIRED = Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));

	private static @Nullable Session active;
	private static @Nullable Session current;
	private static @Nullable User launcherUser;
	private static @Nullable ProfileKeyPairManager launcherKeys;
	private record ForegroundLogin(Account account, User user, Screen returnScreen, @Nullable Session parked) {}
	private record DismissedLogin(Screen error, Screen back, Session parked) {}
	private static @Nullable DismissedLogin afterFailure;
	private static @Nullable ForegroundLogin foregroundLogin;
	private static long backgroundNanos;
	private static boolean parkedWithWorld;
	private static boolean quittingSelectedWorld;
	private static @Nullable IntegratedServer savingWorld;

	private SessionManager() {}

	public static List<Session> sessions() {
		return SESSIONS;
	}

	public static @Nullable Session active() {
		return active;
	}

	public static long backgroundNanos() {
		return backgroundNanos;
	}

	public static void addBackgroundNanos(long nanos) {
		backgroundNanos += nanos;
	}

	public static boolean inBackground() {
		return current != null;
	}

	public static @Nullable Session current() {
		return current;
	}

	public static @Nullable Session byConnection(@Nullable Connection connection) {
		if (connection == null) return null;
		for (Session s : SESSIONS) {
			if (s.ownsConnection(connection)) return s;
		}
		return null;
	}

	public static @Nullable Session byListener(PacketListener listener) {
		if (listener instanceof ClientCommonPacketListenerImpl l) return byConnection(l.connection);
		if (listener instanceof ClientHandshakePacketListenerImpl l) return byConnection(l.connection);
		return null;
	}

	public static boolean isBackground(@Nullable Session s) {
		return s != null && s != active && !s.closed;
	}

	public static boolean isRetired(@Nullable Connection connection) {
		return connection != null && RETIRED.contains(connection);
	}

	public static int liveCount() {
		int n = 0;
		for (Session s : SESSIONS) {
			if (!s.closed) n++;
		}
		return n;
	}

	public static @Nullable Session sessionOf(Account account) {
		Session foreground = active;
		if (foreground != null && matches(foreground, account)) return foreground;
		for (Session s : SESSIONS) {
			if (matches(s, account)) return s;
		}
		return null;
	}

	public static List<Session> sessionsOf(Account account) {
		List<Session> sessions = new ArrayList<>();
		for (Session s : SESSIONS) {
			if (!matches(s, account)) continue;
			if (s == active) sessions.addFirst(s);
			else sessions.add(s);
		}
		return sessions;
	}

	private static boolean matches(Session session, Account account) {
		return !session.closed && (session.account.id.equals(account.id)
			|| session.user.getProfileId().equals(account.uuid));
	}

	public static @Nullable Session sessionOf(Account account, SessionEndpoint endpoint) {
		for (Session s : SESSIONS) {
			if (!s.closed && (matches(s, account) || s.name().equalsIgnoreCase(account.name))
				&& onEndpoint(s, endpoint)) return s;
		}
		return null;
	}

	public static @Nullable Session sessionOf(User user, SessionEndpoint endpoint) {
		for (Session s : SESSIONS) {
			if (!s.closed && (s.user.getProfileId().equals(user.getProfileId()) || s.name().equalsIgnoreCase(user.getName()))
				&& onEndpoint(s, endpoint)) return s;
		}
		return null;
	}

	private static boolean onEndpoint(Session session, SessionEndpoint endpoint) {
		ServerData server = session.serverData;
		return server != null && SessionEndpoint.of(server.ip).equals(endpoint);
	}

	public static String accounts(int n) {
		return L10n.accounts(n);
	}

	private static void retire(Session s) {
		Connection c = s.connection;
		if (c != null) RETIRED.add(c);
	}

	static void drop(Session s) {
		// The row was already disposed when it closed; removing scrollback is not a second disconnect.
		SESSIONS.remove(s);
	}

	/** IAS and other account selectors can replace the menu identity while sessions remain parked. */
	public static void syncLauncherIdentity(Minecraft mc) {
		if (!mc.isSameThread() || active != null || current != null || foregroundLogin != null) return;
		if (mc.level != null && launcherUser != null) return;
		User user = mc.getUser();
		ProfileKeyPairManager keys = mc.getProfileKeyPairManager();
		if (user == launcherUser && keys == launcherKeys) return;
		launcherUser = user;
		launcherKeys = keys;
		AccountStore.recordLauncher(user, keys);
	}

	static boolean isForegroundLoginPending() {
		return foregroundLogin != null;
	}

	static void beginForegroundLogin(Account account, AccountAuth.Credentials credentials, Screen returnScreen, @Nullable Session parked) {
		Minecraft mc = Minecraft.getInstance();
		syncLauncherIdentity(mc);
		afterFailure = null;
		foregroundLogin = new ForegroundLogin(account, credentials.user(), returnScreen, parked);
		mc.user = credentials.user();
		mc.profileKeyPairManager = credentials.keys();
	}

	static @Nullable Session cancelForegroundLogin(Minecraft mc) {
		ForegroundLogin attempt = foregroundLogin;
		if (attempt == null) return null;
		foregroundLogin = null;
		// Only undo our temporary selection. Another account selector can have replaced it meanwhile.
		if (mc.getUser() != attempt.user()) return null;
		restoreLauncher(mc);
		return attempt.parked();
	}

	static void resumeFailedLogin(Minecraft mc, @Nullable Session parked) {
		if (parked == null || parked.closed || parked.reconfiguring || parked.connection == null
				|| !parked.connection.isConnected() || !parked.isPlayable() || current != null || active != null
				|| mc.level != null || foregroundLogin != null || mc.getUser() != launcherUser) return;
		changeSession(parked, false); // Never open a new socket or select an unrelated parked account.
	}

	private static void restoreLauncher(Minecraft mc) {
		if (launcherUser != null && launcherKeys != null) {
			mc.user = launcherUser;
			mc.profileKeyPairManager = launcherKeys;
		}
	}

	public static void runIn(Session s, Runnable task) {
		if (current == s || s == active) {
			task.run();
			return;
		}
		if (current != null) {
			TwinlyClient.LOGGER.warn("Nested background context {} inside {}", s.id, current.id);
			task.run();
			return;
		}
		Minecraft mc = Minecraft.getInstance();
		FOREGROUND.capture(mc);
		s.ctx.apply(mc);
		current = s;
		try {
			task.run();
		} finally {
			try {
				s.captureBackground(mc);
			} finally {
				current = null;
				try {
					FOREGROUND.apply(mc);
				} finally {
					// The last background tick may be followed by an unrelated world change.
					FOREGROUND.release();
				}
			}
			LocalPlayer p = s.ctx.player;
			if (p != null && p.input != IDLE_INPUT) p.input = IDLE_INPUT;
		}
	}

	static Session create(Account account, User user, ProfileKeyPairManager keys, @Nullable ServerData server, boolean managed) {
		Minecraft mc = Minecraft.getInstance();
		syncLauncherIdentity(mc);
		Session s = new Session(account, user, keys, server, managed);
		s.ctx.user = user;
		s.ctx.keys = keys;
		s.ctx.chat = new ChatComponent(mc);
		s.ctx.tabList = new PlayerTabOverlay(mc, mc.gui.hud);
		s.ctx.bossOverlay = new BossHealthOverlay(mc);
		SESSIONS.add(s);
		return s;
	}

	public static void adoptForeground(ClientPacketListener listener) {
		if (inBackground()) return;
		Connection connection = listener.getConnection();
		Session existing = byConnection(connection);
		if (existing != null) {
			SwitchDiagnostics.mark(Kind.WORLD_LOGIN, 0, existing.id);
			finishReconfiguration(existing);
			return;
		}
		pruneClosed(true);
		Minecraft mc = Minecraft.getInstance();
		syncLauncherIdentity(mc);
		ForegroundLogin attempt = foregroundLogin;
		Account account = attempt != null && mc.getUser() == attempt.user() ? attempt.account()
			: AccountStore.all().stream().filter(a -> a.uuid.equals(mc.getUser().getProfileId()))
				.findFirst().orElseGet(AccountStore::launcher);
		Session s = create(account, mc.getUser(), mc.getProfileKeyPairManager(), mc.getCurrentServer(), false);
		foregroundLogin = null;
		s.ctx.chat = mc.gui.hud.chat;
		s.ctx.tabList = mc.gui.hud.tabList;
		s.ctx.bossOverlay = mc.gui.hud.bossOverlay;
		s.connection = connection;
		ServerPacks.adopt(s, connection);
		active = s;
		SwitchDiagnostics.mark(Kind.WORLD_LOGIN, 1, s.id);
		SessionChat.join(s);
		ModCompat.onAdoptForeground(s, listener);
		SessionAlerts.joined(s);
	}

	public static void onBackgroundLogin() {
		Session s = current;
		if (s == null) return;
		SwitchDiagnostics.mark(Kind.WORLD_LOGIN, 0, -s.id);
		SessionChat.join(s);
		if (!finishReconfiguration(s)) SessionAlerts.joined(s);
	}

	public static void onConfigurationStart(ClientPacketListener listener) {
		Session session = byConnection(listener.getConnection());
		if (session != null && !session.closed) {
			SessionDiagnostics.transition(Kind.CONFIGURATION_BEGIN, session);
			JourneyCache.forget(session.id);
			session.beginReconfiguration();
		}
	}

	public static void onConfigurationFinished(Connection connection) {
		Session session = byConnection(connection);
		SwitchDiagnostics.mark(Kind.CONFIGURATION_FINISHED, 0, SessionDiagnostics.owner(session));
		if (session != null && session.reconfiguring && !session.closed) SessionAlerts.reconfigured(session);
	}

	private static boolean finishReconfiguration(Session session) {
		if (!session.reconfiguring) return false;
		session.reconfiguring = false;
		return true;
	}

	public static boolean markSearchDirty() {
		Session s = current;
		if (s == null) return false;
		s.searchDirty = true;
		return true;
	}

	public static void tickBackground() {
		if (current != null) return;
		Minecraft mc = Minecraft.getInstance();
		// Keep the private world's slot reserved until vanilla has flushed the save and released its lock.
		if (savingWorld != null && savingWorld.isShutdown()) {
			if (mc.singleplayerServer == savingWorld) {
				mc.singleplayerServer = null;
				((MinecraftAccessor) mc).twinly$setLocalServer(false);
			}
			savingWorld = null;
		}
		// If the owner unexpectedly left, save its world outside nested packet handling.
		// Park an unrelated server temporarily so vanilla cannot tear down its connection.
		if (savingWorld == null && (active == null ? parkedWithWorld : !LanWorld.isHost(active))
				&& LanWorld.hosting() && LanWorld.host() == null) {
			Session resume = active != null && LanWorld.external(active) && !active.closed && mc.player != null ? active : null;
			if (resume != null) parkToMenu(mc, resume);
			mc.disconnectFromWorld(L10n.c("twinly.disconnect.left"));
			if (resume != null && resume.isPlayable()) changeSession(resume, false);
			return;
		}
		ForegroundLogin attempt = foregroundLogin;
		Screen screen = mc.gui.screen();
		if (afterFailure != null && screen != afterFailure.error()) {
			DismissedLogin pending = afterFailure;
			afterFailure = null;
			if (screen == pending.back()) resumeFailedLogin(mc, pending.parked());
		}
		if (attempt != null && mc.level == null && (screen == attempt.returnScreen()
				|| screen instanceof DisconnectedScreen || screen instanceof TitleScreen)) {
			Session parked = cancelForegroundLogin(mc);
			if (screen == attempt.returnScreen()) resumeFailedLogin(mc, parked);
			else if (screen instanceof DisconnectedScreen && parked != null)
				afterFailure = new DismissedLogin(screen, attempt.returnScreen(), parked);
		}
		syncLauncherIdentity(mc);
		SessionChat.tickRestore();
		BackgroundWatch.tickPings();
		ServerPacks.tick();
		ModCompat.tick();
		for (Session s : SESSIONS) {
			if (s == active || s.closed || s.connection == null) continue;
			long start = System.nanoTime();
			SessionLoad.begin(s);
			try {
				runIn(s, () -> tickOne(s));
			} catch (Throwable t) {
				crashed(s, t);
			} finally {
				SessionLoad.end();
			}
			long spent = System.nanoTime() - start;
			s.recordTick(spent);
			SwitchDiagnostics.slowSession(Kind.SLOW_SESSION_TICK, spent, -s.id);
			backgroundNanos += spent;
		}
	}

	public static void crashed(Session s, Throwable t) {
		for (Throwable c = t; c != null; c = c.getCause()) {
			if (c instanceof OutOfMemoryError oom) throw oom;
		}
		TwinlyClient.LOGGER.error("Session {} ({}) crashed, disconnecting it", s.name(), s.serverAddress(), t);
		if (s.closed) return;
		closeSession(s, L10n.c("twinly.disconnect.client_error", t.getClass().getSimpleName()));
		SessionAlerts.crashed(s);
	}

	private static void tickOne(Session s) {
		Minecraft mc = Minecraft.getInstance();
		Connection c = s.connection;
		if (c == null) return;
		if (!c.isConnected()) {
			c.handleDisconnection();
			return;
		}
		// Keep pending login, packets and disconnects alive but do not tick a paused
		// player or vehicle, send input, or signal a simulated tick to the server.
		if (mc.gameMode == null || mc.level == null || mc.player == null || pausedOwner(mc, s)) {
			c.tick();
			return;
		}
		mc.gameMode.tick();
		ClientLevel level = mc.level;
		LocalPlayer player = mc.player;
		if (s.closed || level == null || player == null) return;
		Entity root = player.getRootVehicle();
		// ClientLevel.hasChunk always returns true. Wait for real terrain before ticking gravity.
		if (level.getChunkSource().hasChunk(SectionPos.blockToSectionCoord(root.getBlockX()), SectionPos.blockToSectionCoord(root.getBlockZ()))) {
			level.guardEntityTick(level::tickNonPassenger, root);
		}
		ClientPacketListener l = mc.getConnection();
		if (l != null) l.send(ServerboundClientTickEndPacket.INSTANCE);
		BackgroundWatch.watchDeath(s, player);
	}

	static void onConnectFailed(Session s, String msg) {
		if (s.closed) return;
		// DNS/auth may have failed before any socket existed, or the handshake after it was installed.
		closeBackground(s, Component.literal(msg));
		SessionAlerts.connectFailed(s, msg);
	}

	/** Never park a session we cannot resume (login, world transition, stale LAN or closing save). */
	public static boolean canPark(@Nullable Session session) {
		Minecraft mc = Minecraft.getInstance();
		return session != null && session == active && !session.closed && !session.reconfiguring
			&& mc.isSameThread() && mc.isRunning() && current == null && foregroundLogin == null
			&& !quittingSelectedWorld && savingWorld == null && mc.player != null && mc.level != null
			&& mc.gameMode != null && session.connection != null && session.connection.isConnected()
			&& mc.player.connection == session.listener() && LanWorld.canSwitchTo(session);
	}

	public static boolean parkActive() {
		return parkActive(active);
	}

	/** Bind UI actions to the original session. A stale button must not park its replacement. */
	public static boolean parkActive(@Nullable Session session) {
		if (!canPark(session) || warnIfRecording()) return false;
		Minecraft mc = Minecraft.getInstance();
		parkedWithWorld = LanWorld.hosting();
		return parkToMenu(mc, session);
	}

	private static boolean pausedOwner(Minecraft mc, Session session) {
		return LanWorld.isHost(session) && mc.singleplayerServer instanceof ParkedWorld world && world.twinly$pauseOwner();
	}

	private static void updateWorldPause(Minecraft mc) {
		if (mc.singleplayerServer instanceof ParkedWorld world) {
			Session owner = LanWorld.host();
			world.twinly$setOwnerParked(owner != null && owner != active);
		}
	}

	private static boolean parkToMenu(Minecraft mc, Session session) {
		captureActive(mc, session);
		ModCompat.onPark(session);
		RendererSwapCompat.beforeWorldChange(mc);
		active = null;
		updateWorldPause(mc);
		mc.level = null;
		mc.player = null;
		mc.gameMode = null;
		mc.hitResult = null;
		mc.crosshairPickEntity = null;
		mc.gui.hud.chat = new ChatComponent(mc);
		mc.gui.hud.tabList = new PlayerTabOverlay(mc, mc.gui.hud);
		mc.gui.hud.bossOverlay = new BossHealthOverlay(mc);
		restoreLauncher(mc);
		mc.updateLevelInEngines(null);
		mc.gui.setScreen(new TitleScreen());
		ClientPacketListener listener = session.listener();
		if (listener != null) listener.broadcastClientInformation(backgroundInfo(mc.options.buildPlayerInformation()));
		return true;
	}

	private static void captureActive(Minecraft mc, Session session) {
		if (mc.player != null && mc.player.containerMenu != mc.player.inventoryMenu) mc.player.closeContainer();
		mc.gui.setScreen(null);
		KeyMapping.releaseAll();
		session.ctx.capture(mc);
		session.ctx.screen = null;
		if (session.ctx.player != null) session.ctx.player.input = IDLE_INPUT;
		session.wasDead = session.ctx.player != null && session.ctx.player.isDeadOrDying();
	}

	public static void recordForegroundTick(@Nullable Session session, long nanos) {
		if (session == null || session != active) return;
		session.recordTick(nanos);
		LocalPlayer player = Minecraft.getInstance().player;
		if (player != null) BackgroundWatch.watchDeath(session, player);
	}

	public static boolean warnIfRecording() {
		if (!FlashbackCompat.recording()) return false;
		Notifications.push(Notifications.Kind.WARN, L10n.t("twinly.notify.flashback"), L10n.t("twinly.notify.flashback_sub"));
		return true;
	}

	public static boolean switchTo(Session target) {
		return changeSession(target, false, true);
	}

	private static boolean changeSession(Session target, boolean recoveringHost) {
		return changeSession(target, recoveringHost, false);
	}

	private static boolean changeSession(Session target, boolean recoveringHost, boolean playerRequested) {
		Minecraft mc = Minecraft.getInstance();
		if (current != null || foregroundLogin != null || target == active || target.closed) return false;
		if (target.ctx.player == null || target.ctx.level == null || target.ctx.gameMode == null) return false;
		if (!LanWorld.canSwitchTo(target)) {
			Notifications.push(Notifications.Kind.INFO, L10n.t("twinly.notify.leave_singleplayer"), L10n.t("twinly.notify.leave_singleplayer_sub"));
			return false;
		}

		// A forced disconnect must still restore the integrated owner. Menu activation has no old world.
		if (!recoveringHost && active != null && warnIfRecording()) return false;
		int trace = SwitchDiagnostics.beginSwitch(-target.id);
		Session prev = active;
		if (trace != 0) {
			int context = prev == null ? 1 : 0;
			if (prev != null && LanWorld.isHost(prev)) context |= 2;
			if (LanWorld.isHost(target)) context |= 4;
			if (mc.level != null && !mc.level.dimension().equals(target.ctx.level.dimension())) context |= 8;
			if (prev != null && prev.serverData != null && target.serverData != null
					&& !prev.serverData.ip.equalsIgnoreCase(target.serverData.ip)) context |= 16;
			for (Session s : SESSIONS) if (!s.closed && s.reconfiguring) context |= 32;
			SwitchDiagnostics.mark(Kind.SWITCH_CONTEXT, context, SessionDiagnostics.owner(prev));
		}
		Screen menu = prev == null && mc.level == null ? mc.gui.screen() : null;
		if (prev != null && !prev.closed) captureActive(mc, prev);
		ModCompat.beforeSwitch(prev, target);
		RendererSwapCompat.beforeWorldChange(mc);

		parkedWithWorld = false;
		active = target;
		target.ctx.screen = null;
		target.ctx.apply(mc);
		dev.twinly.compat.ViaAccountHooks.selected(target.connection);
		updateWorldPause(mc);
		if (menu != null) menu.removed();
		long engineStart = SwitchDiagnostics.startTimer();
		mc.updateLevelInEngines(target.ctx.level);
		TerrainActivation.restore(target.ctx.level);
		SwitchDiagnostics.finishTimer(Kind.WORLD_ENGINE_UPDATE, engineStart);
		mc.setCameraEntity(target.ctx.player);
		LocalPlayer player = target.ctx.player;
		player.input = new KeyboardInput(mc.options);
		target.ctx.clearWorld();
		target.account.lastUsedAt = System.currentTimeMillis();

		ModCompat.afterSwitch(target);
		ClientPacketListener tl = target.listener();
		if (tl != null) {
			target.deferred.prioritize(player.chunkPosition());
			tl.broadcastClientInformation(mc.options.buildPlayerInformation());
			mc.options.setServerRenderDistance(tl.serverChunkRadius);
			if (target.searchDirty && mc.level != null) {
				long searchStart = SwitchDiagnostics.startTimer();
				target.searchDirty = false;
				var book = player.getRecipeBook();
				book.rebuildCollections();
				tl.searchTrees().updateRecipes(book, mc.level);
				tl.searchTrees().updateCreativeTags(List.copyOf(CreativeModeTabs.searchTab().getDisplayItems()));
				SwitchDiagnostics.finishTimer(Kind.SEARCH_REBUILD, searchStart);
			}
		}
		ServerPacks.onSwitch(prev, target);
		// Do not rebuild while a resource reload is already preparing a different terrain model.
		if (!PackReload.busy()) RendererSwapCompat.prepareTerrain(mc);
		if (prev != null && !prev.closed) {
			ClientPacketListener pl = prev.listener();
			if (pl != null) pl.broadcastClientInformation(backgroundInfo(mc.options.buildPlayerInformation()));
		}

		Screen pending = target.pendingScreen;
		target.pendingScreen = null;
		if (player.isDeadOrDying()) {
			mc.gui.setScreen(new DeathScreen(null, mc.level != null && mc.level.getLevelData().isHardcore(), player));
		} else if (pending != null && !(pending instanceof DeathScreen)) {
			mc.gui.setScreen(pending);
		}
		boolean settling = playerRequested && SwapHandover.begin(mc, target);
		if (!settling) {
			if (mc.gui.screen == null) mc.mouseHandler.grabMouse();
			Notifications.switched(target);
		}
		SessionChat.onSwitched();
		SwitchDiagnostics.endSwitch(trace);
		return true;
	}

	public static void cycle(int dir) {
		List<Session> playable = new ArrayList<>();
		for (Session s : SESSIONS) {
			if (s == active || (s.isPlayable() && LanWorld.canSwitchTo(s))) playable.add(s);
		}
		if (playable.size() < 2) {
			Notifications.push(Notifications.Kind.INFO, L10n.t("twinly.notify.nowhere_to_switch"), L10n.t("twinly.notify.nowhere_to_switch_sub"));
			return;
		}
		int idx = Math.max(0, playable.indexOf(active));
		switchTo(playable.get(Math.floorMod(idx + dir, playable.size())));
	}

	public static boolean switchToSlot(int slot) {
		List<Session> live = SESSIONS.stream().filter(s -> !s.closed).toList();
		if (slot >= live.size()) {
			if (live.size() > 1) {
				Notifications.push(Notifications.Kind.INFO, L10n.t("twinly.notify.no_slot", slot + 1),
					L10n.t("twinly.notify.no_slot_sub", L10n.accounts(live.size())));
			}
			return false;
		}
		Session s = live.get(slot);
		if (s == active) return false;
		if (switchTo(s)) return true;
		if (!s.isPlayable()) {
			Notifications.push(Notifications.Kind.INFO, L10n.t("twinly.notify.not_ready", s.name(), s.status().label().toLowerCase()),
				L10n.t("twinly.notify.not_ready_sub"));
		}
		return false;
	}

	public static ClientInformation backgroundInfo(ClientInformation ci) {
		return new ClientInformation(
			ci.language(), BACKGROUND_VIEW_DISTANCE, ci.chatVisibility(), ci.chatColors(),
			ci.modelCustomisation(), ci.mainHand(), ci.textFilteringEnabled(), ci.allowsListing(), ci.particleStatus()
		);
	}

	/** Esc -> Disconnect must not tear down a different game running in this process. */
	public static boolean leaveRemoteOnly(Component reason) {
		Session leaving = active;
		if (current != null || leaving == null || !LanWorld.hosting() || !LanWorld.external(leaving)
				|| !Minecraft.getInstance().isRunning() || LanWorld.host() == null) return false;
		closeSession(leaving, reason);
		return true;
	}

	/** The in-memory owner is the only session allowed to save its integrated world. */
	public static boolean canQuitWorld(Session owner) {
		Minecraft mc = Minecraft.getInstance();
		IntegratedServer server = mc.singleplayerServer;
		return current == null && !quittingSelectedWorld && savingWorld == null && server != null
			&& server.isRunning() && owner == LanWorld.host() && owner.isPlayable()
			&& (owner == active || (!server.isPublished() && (active == null || LanWorld.external(active))));
	}

	/** Called only by the explicit Save and Quit action, never by a background packet or a stale row. */
	public static boolean saveAndQuitWorld(Session owner) {
		Minecraft mc = Minecraft.getInstance();
		if (!mc.isSameThread() || !mc.isRunning() || foregroundLogin != null || !canQuitWorld(owner)) return false;
		Component reason = L10n.c("twinly.disconnect.user");
		if (owner == active) {
			quittingSelectedWorld = true;
			try {
				mc.disconnectFromWorld(reason);
			} finally {
				quittingSelectedWorld = false;
			}
		} else {
			// Minecraft.disconnectFromWorld would close the foreground connection, clear its
			// HUD, packs and render state. Stop only this server, using vanilla's saving path.
			IntegratedServer server = mc.singleplayerServer;
			if (server == null || owner.connection == null) return false;
			parkedWithWorld = false;
			savingWorld = server;
			SessionDiagnostics.transition(Kind.BACKGROUND_CLOSE, owner);
			markClosed(owner, reason);
			retire(owner);
			owner.connection.disconnect(reason);
			server.halt(false);
			cleanup(owner);
			SESSIONS.remove(owner);
		}
		return true;
	}

	public static void closeSession(Session s, Component reason) {
		if (s.closed) return;
		// The owner's in-memory connection controls the world lifetime, not a spare account.
		if (s != active && LanWorld.isHost(s)) return;
		if (s == active && !LanWorld.isHost(s) && LanWorld.hosting()) {
			Session host = LanWorld.host();
			if (host == null || !changeSession(host, false)) return;
		}
		if (s == active) {
			Minecraft.getInstance().disconnectFromWorld(reason);
			return;
		}
		closeBackground(s, reason);
	}

	/** Only for a session that is not the foreground connection. */
	private static void closeBackground(Session s, Component reason) {
		// isBackground becomes false as soon as closed is set. Retire first so even an
		// immediate Fabric disconnect cannot unload the active account's map and voice.
		SessionDiagnostics.transition(Kind.BACKGROUND_CLOSE, s);
		synchronized (s) {
			retire(s);
			markClosed(s, reason);
		}
		try {
			Connection c = s.connection;
			if (c != null) c.disconnect(reason);
		} finally {
			cleanup(s);
		}
	}

	private static void markClosed(Session s, Component reason) {
		if (s.history != null) s.history.endGuard();
		JourneyCache.forget(s.id);
		s.closeRow(reason);
	}

	/** Returns true if vanilla disconnect handling should be skipped. */
	public static boolean onDisconnected(Session s, Component reason) {
		if (s.closed) return true;
		SwitchDiagnostics.mark(Kind.DISCONNECT, s.reconfiguring ? 1 : 0, SessionDiagnostics.owner(s));
		if (s == active && !LanWorld.isHost(s) && LanWorld.hosting() && Minecraft.getInstance().isRunning()) {
			// A LAN guest disconnect or an unrelated server kick must not stop the owner.
			Session host = LanWorld.host();
			if (host != null) changeSession(host, true);
		}
		if (s != active) SessionDiagnostics.transition(Kind.BACKGROUND_CLOSE, s);
		markClosed(s, reason);
		SessionAlerts.disconnected(s, reason);
		if (s == active) return false;
		cleanup(s);
		return true;
	}

	public static void onForegroundDisconnect() {
		if (inBackground()) return;
		Minecraft mc = Minecraft.getInstance();
		Session leaving = active;
		parkedWithWorld = false;
		active = null;
		ServerPacks.onWorldClosed();
		ModCompat.onForegroundDisconnect();
		if (leaving != null && !leaving.closed) {
			markClosed(leaving, L10n.c("twinly.disconnect.left"));
		}
		if (leaving != null) {
			// A chat mod may keep the previous vanilla HUD on leave. Never adopt it into the next account.
			if (mc.gui.hud.chat == leaving.ctx.chat) mc.gui.hud.chat = new ChatComponent(mc);
		}
		// Save and Quit (even from the guest's screen) owns the entire local world. Never
		// park its in-memory owner or its loopback connections across different saves.
		if (LanWorld.hosting()) {
			for (Session s : SESSIONS) {
				if (!s.closed && (LanWorld.isHost(s) || s.lanWorld != null)) {
					closeBackground(s, L10n.c("twinly.disconnect.left"));
				}
			}
		}
		if (leaving != null && !quittingSelectedWorld && !TwinlyConfig.get().keepSessions) closeAll(L10n.c("twinly.disconnect.generic"));
		// Vanilla still owns its foreground listener and will close it itself. Only drop Twinly's references.
		if (leaving != null) releaseState(leaving);
		SESSIONS.removeIf(s -> s.closed);
		if (leaving != null) restoreLauncher(mc);
		int live = liveCount();
		if (leaving != null && live > 0) {
			Notifications.push(Notifications.Kind.INFO, L10n.t("twinly.notify.still_online", L10n.accounts(live)),
				L10n.t(live == 1 ? "twinly.notify.still_online_one" : "twinly.notify.still_online_many"));
		}
	}

	public static void shutdown() {
		if (inBackground()) return;
		closeAll(L10n.c("twinly.disconnect.game_closed"));
		SessionChat.shutdown();
	}

	private static void closeAll(Component reason) {
		for (Session s : SESSIONS) {
			if (s == active || s.closed) continue;
			closeBackground(s, reason);
		}
	}

	private static void cleanup(Session s) {
		// Also retire server-initiated closes before dropping strong references.
		retire(s);
		ClientPacketListener l = s.listener();
		if (l != null && s != active) {
			try {
				l.close();
			} catch (Throwable ignored) {
			}
		}
		releaseState(s);
		SwitchDiagnostics.mark(Kind.BACKGROUND_CLEANUP, 0, -s.id);
	}

	private static void releaseState(Session s) {
		retire(s);
		try {
			ModCompat.onSessionClosed(s);
		} finally {
			s.releaseClosed();
		}
	}

	public static void pruneClosed(boolean all) {
		for (Session s : SESSIONS) {
			if (s.closed && (all || s != active)) {
				retire(s);
			}
		}
		SESSIONS.removeIf(s -> s.closed && (all || s != active));
	}

	public static void remove(Session s) {
		if (!s.closed) closeSession(s, L10n.c("twinly.disconnect.user"));
		if (s != active && s.closed) drop(s);
	}

	public static void onBackgroundScreen(@Nullable Screen screen) {
		Session s = current;
		if (s == null) return;
		if (screen instanceof DeathScreen) {
			BackgroundWatch.onDeathScreen(s);
			return;
		}
		if (screen == null || SessionScreens.isTransient(screen)) {
			if (screen == null) s.pendingScreen = null;
			return;
		}
		s.pendingScreen = screen;
		if (SessionScreens.needsAttention(screen)) {
			Notifications.push(Notifications.Kind.WARN,
				L10n.t("twinly.notify.action_needed", s.name()),
				L10n.t("twinly.notify.action_needed_sub"));
		}
	}

	public static void onChat(ChatComponent component, Component message) {
		SessionChat.onChat(component, message);
	}

	public static void onPacketHandled(@Nullable Session s) {
		if (s != null) s.recordPacket();
	}

	public static boolean isMention(String text, String name) {
		return SessionChat.isMention(text, name);
	}
}
