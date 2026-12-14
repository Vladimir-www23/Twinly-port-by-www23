package dev.twinly.session;

import dev.twinly.L10n;
import dev.twinly.account.Account;
import java.lang.ref.WeakReference;
import java.util.ArrayDeque;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.User;
import net.minecraft.client.gui.components.BossHealthOverlay;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.gui.components.PlayerTabOverlay;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ClientConfigurationPacketListenerImpl;
import net.minecraft.client.multiplayer.ClientHandshakePacketListenerImpl;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.multiplayer.ProfileKeyPairManager;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketListener;
import net.minecraft.network.chat.Component;
import net.minecraft.util.StringUtil;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.HitResult;
import org.jspecify.annotations.Nullable;

/**
 * One account connected to a server. When the session is in the background its world,
 * player and HUD state live here; when it is active they live in {@link Minecraft}.
 */
public final class Session {
	public enum Status {
		CONNECTING("twinly.status.connecting"),
		LOGGING_IN("twinly.status.logging_in"),
		CONFIGURING("twinly.status.configuring"),
		LOADING("twinly.status.loading"),
		ONLINE("twinly.status.online"),
		DISCONNECTED("twinly.status.disconnected");

		private final String key;

		Status(String key) {
			this.key = key;
		}

		public String label() {
			return L10n.t(key);
		}
	}

	private static int counter;

	public final int id = ++counter;
	public final Account account;
	/** True if Twinly opened this connection. The session the player joined through vanilla is not managed. */
	public final boolean managed;
	public final long createdAt = System.currentTimeMillis();

	public User user;
	public ProfileKeyPairManager keys;
	public @Nullable ServerData serverData;
	public volatile @Nullable Connection connection;
	/** Only identify late callbacks; a disconnected row must not keep the transport alive. */
	private @Nullable WeakReference<Connection> retiredConnection;
	public volatile @Nullable Component statusMessage;
	public volatile @Nullable Component disconnectReason;
	public volatile boolean closed;

	/** Context while in the background. Swapped into {@link Minecraft} by {@link SessionManager}. */
	final Context ctx = new Context();
	/** A screen the server tried to open while this session was in the background. */
	@Nullable Screen pendingScreen;
	/** Chunk packets kept unparsed while in the background. */
	final ChunkDeferral deferred = new ChunkDeferral();

	/** Non-null only for an account joining our own published world. */
	@Nullable LanWorld lanWorld;

	public int unreadChat;
	public @Nullable Component lastChat;
	public long lastChatAt;
	boolean wasDead;
	boolean reconfiguring;
	/** Server resource packs this server pushed to the account, in order. */
	final java.util.LinkedHashMap<java.util.UUID, ServerPacks.Pack> packs = new java.util.LinkedHashMap<>();
	/** How far the server was answered for each pack: see {@link ServerPacks} stages. */
	final java.util.Map<java.util.UUID, Integer> packStage = new java.util.HashMap<>();
	/** Recipe/creative search indexes were skipped in the background and must be built on switch. */
	boolean searchDirty;
	/** Round trip measured with ping requests, smoothed; -1 until the first answer. */
	private volatile int rtt = -1;
	long lastPingSent;
	/** Recent chat, newest last. Kept for every session (on screen too) so the hub can show it. */
	private final ArrayDeque<ChatLine> chatLog = new ArrayDeque<>();
	private static final int CHAT_LOG = 200;

	/** Old scrollback must never send commands through a replacement connection. */
	public record ChatLine(long at, Component text, WeakReference<ClientPacketListener> origin) {
		public boolean from(@Nullable ClientPacketListener listener) {
			return listener != null && origin.get() == listener;
		}
	}

	// Load counters: cheap enough to keep always on, read by the hub tooltip.
	final SessionLoad load = new SessionLoad();
	private float tickMicros;
	private int packetsThisSecond, packetsPerSecond;
	private long packetSecond;

	Session(Account account, User user, ProfileKeyPairManager keys, @Nullable ServerData serverData, boolean managed) {
		this.account = account;
		this.user = user;
		this.keys = keys;
		this.serverData = serverData;
		this.managed = managed;
	}

	boolean ownsConnection(Connection candidate) {
		return connection == candidate || (retiredConnection != null && retiredConnection.get() == candidate);
	}

	/** A disconnect may run inside a packet or tick. Never capture the just-released world again. */
	void captureBackground(Minecraft mc) {
		if (closed) return;
		boolean changedWorld = ctx.level != mc.level;
		ctx.capture(mc);
		ctx.screen = null;
		// A parked view is never picked again until activation. Do not carry an old entity across worlds.
		if (changedWorld || reconfiguring) ctx.clearPick();
	}

	/** The old backend is gone. New configuration prompts must still be kept when they arrive. */
	void beginReconfiguration() {
		reconfiguring = true;
		pendingScreen = null;
		deferred.clear();
		ctx.clearPick();
	}

	/** Keep account, reconnect address, reason and chat history, but not a live listener graph. */
	void releaseClosed() {
		if (!closed) throw new IllegalStateException("Cannot release an open session");
		Connection old = connection;
		if (old != null) {
			retiredConnection = new WeakReference<>(old);
			connection = null;
		}
		load.releaseConnection();
		ctx.release();
		deferred.clear();
		pendingScreen = null;
		packs.clear();
		packStage.clear();
		reconfiguring = false;
		searchDirty = false;
	}

	public boolean isActive() {
		return SessionManager.active() == this;
	}

	public @Nullable LocalPlayer player() {
		return isActive() && !SessionManager.inBackground() ? Minecraft.getInstance().player : ctx.player;
	}

	public @Nullable ClientLevel level() {
		return isActive() && !SessionManager.inBackground() ? Minecraft.getInstance().level : ctx.level;
	}

	public @Nullable ClientPacketListener listener() {
		Connection c = connection;
		return c != null && c.getPacketListener() instanceof ClientPacketListener l ? l : null;
	}

	public Status status() {
		if (closed) return Status.DISCONNECTED;
		Connection c = connection;
		if (c == null) return Status.CONNECTING;
		PacketListener l = c.getPacketListener();
		if (l instanceof ClientHandshakePacketListenerImpl) return Status.LOGGING_IN;
		if (l instanceof ClientConfigurationPacketListenerImpl) return Status.CONFIGURING;
		if (l instanceof ClientPacketListener) return player() != null && level() != null ? Status.ONLINE : Status.LOADING;
		return Status.CONNECTING;
	}

	public boolean isPlayable() {
		return status() == Status.ONLINE;
	}

	public String name() {
		return user.getName();
	}

	public String serverAddress() {
		ServerData data = serverData;
		return data != null ? data.ip : LanWorld.isHost(this) ? L10n.t("twinly.sessions.singleplayer") : "-";
	}

	public @Nullable PlayerTabOverlay tabList() {
		return isActive() && !SessionManager.inBackground() ? Minecraft.getInstance().gui.hud.getTabList() : ctx.tabList;
	}

	/** Chunks waiting to be loaded when the player switches here. */
	public int deferredChunks() {
		return deferred.size();
	}

	/** Ping in ms: own measurement when the server answers ping requests, else the tab list value. */
	public int ping() {
		ClientPacketListener l = listener();
		if (l == null) return -1;
		int own = rtt;
		if (own >= 0) return own;
		PlayerInfo info = l.getPlayerInfo(user.getProfileId());
		return info != null && info.getLatency() > 0 ? info.getLatency() : -1;
	}

	/** Network thread: a pong for one of our ping requests. */
	public void onPong(long sample) {
		if (sample < 0 || sample > 30_000) return;
		int prev = rtt;
		rtt = prev < 0 ? (int) sample : Math.round(prev * 0.6f + sample * 0.4f);
	}

	public @Nullable Screen pendingScreen() {
		return pendingScreen;
	}

	/** Sends a chat line (or /command) from this account, whether on screen or in the background. Client thread only. */
	public boolean say(String text) {
		Minecraft mc = Minecraft.getInstance();
		if (!mc.isSameThread()) throw new IllegalStateException("Session.say runs on the client thread");
		String line = StringUtil.trimChatMessage(text.strip().replaceAll("\\s+", " "));
		if (line.isEmpty() || (!isPlayable() && !isActive())) return false;
		boolean[] sent = {false};
		SessionManager.runIn(this, () -> {
			ClientPacketListener c = mc.getConnection();
			if (c == null || mc.player == null) return;
			if (line.startsWith("/")) {
				String cmd = line.substring(1).strip();
				if (cmd.isEmpty() || cmd.length() > 256) return;
				c.sendCommand(cmd);
			} else {
				c.sendChat(line);
			}
			sent[0] = true;
		});
		return sent[0];
	}

	public boolean hasChat() {
		return !chatLog.isEmpty();
	}

	public List<ChatLine> chatLog() {
		return List.copyOf(chatLog);
	}

	void recordChat(Component message) {
		if (chatLog.size() == CHAT_LOG) chatLog.removeFirst();
		chatLog.addLast(new ChatLine(System.currentTimeMillis(), message, new WeakReference<>(listener())));
	}

	void recordTick(long nanos) {
		float us = nanos / 1000f;
		tickMicros = tickMicros == 0 ? us : tickMicros * 0.9f + us * 0.1f;
	}

	/** Client thread: one packet of this session was handled. */
	void recordPacket() {
		long second = System.currentTimeMillis() / 1000;
		if (second != packetSecond) {
			packetsPerSecond = second == packetSecond + 1 ? packetsThisSecond : 0;
			packetsThisSecond = 0;
			packetSecond = second;
		}
		packetsThisSecond++;
	}

	/** Smoothed duration of the client tick attributed to this session, in microseconds. */
	public long bufferedBlockBytes() {
		return deferred.bufferedBlockBytes();
	}

	public float tickMicros() {
		return tickMicros;
	}

	public SessionLoad.Sample loadMetrics() {
		return load.sample(this);
	}

	public int packetsPerSecond() {
		return System.currentTimeMillis() / 1000 - packetSecond > 1 ? 0 : packetsPerSecond;
	}

	/** Everything that is global in {@link Minecraft} but belongs to one session. */
	static final class Context {
		@Nullable ClientLevel level;
		@Nullable LocalPlayer player;
		@Nullable MultiPlayerGameMode gameMode;
		@Nullable Entity camera;
		@Nullable Screen screen;
		@Nullable User user;
		@Nullable ProfileKeyPairManager keys;
		@Nullable ChatComponent chat;
		@Nullable PlayerTabOverlay tabList;
		@Nullable BossHealthOverlay bossOverlay;
		@Nullable HitResult hitResult;
		@Nullable Entity crosshair;
		int serverRenderDistance;

		void capture(Minecraft mc) {
			level = mc.level;
			player = mc.player;
			gameMode = mc.gameMode;
			camera = mc.gameRenderer.mainCamera().entity;
			screen = mc.gui.screen();
			user = mc.user;
			keys = mc.profileKeyPairManager;
			chat = mc.gui.hud.chat;
			tabList = mc.gui.hud.tabList;
			bossOverlay = mc.gui.hud.bossOverlay;
			hitResult = mc.hitResult;
			crosshair = mc.crosshairPickEntity;
			serverRenderDistance = mc.options.serverRenderDistance;
		}

		void apply(Minecraft mc) {
			mc.level = level;
			mc.player = player;
			mc.gameMode = gameMode;
			mc.gameRenderer.mainCamera().entity = camera;
			mc.gui.screen = screen;
			mc.user = user;
			mc.profileKeyPairManager = keys;
			mc.gui.hud.chat = chat;
			mc.gui.hud.tabList = tabList;
			mc.gui.hud.bossOverlay = bossOverlay;
			mc.hitResult = hitResult;
			mc.crosshairPickEntity = crosshair;
			mc.options.serverRenderDistance = serverRenderDistance;
		}

		/** Unlike clearWorld on activation, a scratch / closed context has no HUD to restore later. */
		void release() {
			clearWorld();
			user = null;
			keys = null;
			chat = null;
			tabList = null;
			bossOverlay = null;
			serverRenderDistance = 0;
		}

		void clearWorld() {
			level = null;
			player = null;
			gameMode = null;
			camera = null;
			screen = null;
			clearPick();
		}

		void clearPick() {
			hitResult = null;
			crosshair = null;
		}
	}
}
