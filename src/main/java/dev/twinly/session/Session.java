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

	@Nullable SessionChat history;
	public @Nullable ChatComponent chat() { return ctx.chat; }
	public @Nullable SessionChat history() { return history; }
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
	final SessionPing latency = new SessionPing();
	long lastPingSent;
	/** Recent chat, newest last. Kept for every session (on screen too) so the hub can show it. */
	private final ArrayDeque<ChatLine> chatLog = new ArrayDeque<>();
	private final ArrayDeque<ChatLine> mentions = new ArrayDeque<>();
	private @Nullable List<ChatLine> cachedChat;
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

	/** Connector thread hands a live transport to the client exactly once. Never resurrect a cancelled row. */
	synchronized boolean attachTransport(Connection candidate, User identity, ProfileKeyPairManager identityKeys) {
		if (closed || connection != null) return false;
		user = identity;
		keys = identityKeys;
		ctx.user = identity;
		ctx.keys = identityKeys;
		connection = candidate; // volatile: publish the identity before another thread routes a packet
		return true;
	}

	/** Paired with attachTransport; either the close path or the connector will dispose of its socket. */
	synchronized void closeRow(Component reason) {
		disconnectReason = reason;
		closed = true;
	}

	/** A disconnect may run inside a packet or tick. Never capture the just-released world again. */
	void captureBackground(Minecraft mc) {
		if (closed) return;
		boolean changedWorld = ctx.level != mc.level;
		if (changedWorld) dev.twinly.compat.MalilibSwapCompat.worldRetired(ctx.level);
		ctx.capture(mc);
		ctx.screen = null;
		// A parked view is never picked again until activation. Do not carry an old entity across worlds.
		if (changedWorld || reconfiguring) ctx.clearPick();
	}

	/** The old backend is gone. New configuration prompts must still be kept when they arrive. */
	void beginReconfiguration() {
		if (history != null) history.endGuard();
		reconfiguring = true;
		resetPing();
		pendingScreen = null;
		deferred.clear();
		ctx.clearPick();
	}

	/** Keep account, reconnect address, reason and chat history, but not a live listener graph. */
	void releaseClosed() {
		if (!closed) throw new IllegalStateException("Cannot release an open session");
		resetPing();
		Connection old = connection;
		if (old != null) {
			retiredConnection = new WeakReference<>(old);
			connection = null;
		}
		load.releaseConnection();
		if (history != null) history.detachArchive();
		ctx.release();
		deferred.release();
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

	/** Smoothed round trip in ms. Never reuse an old backend's tab-list value. */
	public int ping() {
		Connection c = connection;
		if (closed || reconfiguring || c == null || c.isMemoryConnection() || !c.isConnected() || listener() == null) return -1;
		return latency.display(System.nanoTime());
	}

	public void resetPing() {
		latency.reset();
	}

	/** Network thread: do not assign a reply to whichever world is currently on screen. */
	public void onPong(long key) {
		if (!closed) latency.reply(key, System.nanoTime());
	}

	public @Nullable Screen pendingScreen() {
		return pendingScreen;
	}

	/** Sends a chat line (or /command) from this account, whether on screen or in the background. Client thread only. */
	public boolean say(String text) {
		return say(text, listener(), true);
	}

	boolean ownsChat(@Nullable ClientPacketListener expected) {
		if (expected == null || closed || reconfiguring || !isPlayable() || listener() != expected
				|| (SessionManager.inBackground() && SessionManager.current() != this)) return false;
		var player = player();
		return player != null && player.connection == expected && expected.getConnection().isConnected()
			&& SessionManager.byConnection(expected.getConnection()) == this;
	}

	boolean say(String text, @Nullable ClientPacketListener expected, boolean remember) {
		Minecraft mc = Minecraft.getInstance();
		if (!mc.isSameThread()) throw new IllegalStateException("Session.say runs on the client thread");
		String line = StringUtil.trimChatMessage(text.strip().replaceAll("\\s+", " "));
		if (line.isEmpty() || !ownsChat(expected)) return false;
		boolean[] sent = {false};
		SessionManager.runIn(this, () -> {
			ClientPacketListener c = mc.getConnection();
			if (c == null || c != expected || mc.player == null || !ownsChat(expected)) return;
			var abilities = mc.player.chatAbilities();
			if (line.startsWith("/")) {
				if (!abilities.canSendCommands()) return;
				String cmd = line.substring(1).strip();
				if (cmd.isEmpty() || cmd.length() > 256) return;
				c.sendCommand(cmd);
			} else {
				if (!abilities.canSendMessages()) return;
				c.sendChat(line);
			}
			if (remember && history != null) history.remember(line);
			sent[0] = true;
		});
		return sent[0];
	}

	public boolean hasChat() {
		return !chatLog.isEmpty();
	}

	public List<ChatLine> chatLog() {
		if (cachedChat == null) cachedChat = List.copyOf(chatLog);
		return cachedChat;
	}

	/** Read one retained message only, never a different one that arrived or replaced it. */
	public @Nullable ChatLine nextMention() {
		return mentions.peekFirst();
	}

	public void viewedMention(ChatLine line) {
		if (mentions.peekFirst() != line) return;
		mentions.removeFirst();
		unreadChat = mentions.size();
	}

	void recordChat(Component message) {
		recordChat(message, false, CHAT_LOG);
	}

	void recordChat(Component message, boolean mention, int max) {
		ChatLine line = new ChatLine(System.currentTimeMillis(), message, new WeakReference<>(listener()));
		chatLog.addLast(line);
		if (mention) mentions.addLast(line);
		while (chatLog.size() > Math.max(1, max)) {
			if (chatLog.removeFirst() == mentions.peekFirst()) mentions.removeFirst();
		}
		unreadChat = mentions.size();
		cachedChat = null;
	}

	long latestChatTime() { return chatLog.getLast().at(); }

	boolean prependChat(ChatLine line, int max) {
		if (chatLog.size() >= max) return false;
		chatLog.addFirst(line);
		cachedChat = null;
		return chatLog.size() < max;
	}

	@Nullable ChatLine removeChat(Component text) {
		var it = chatLog.descendingIterator();
		while (it.hasNext()) {
			var line = it.next();
			if (line.text() != text) continue;
			it.remove();
			mentions.removeIf(entry -> entry == line);
			unreadChat = mentions.size();
			cachedChat = null;
			return line;
		}
		return null;
	}

	/** Disabling mention notifications clears indicators, not retained messages. */
	public void clearMentions() {
		mentions.clear();
		unreadChat = 0;
	}

	void clearChat() {
		chatLog.clear();
		clearMentions();
		cachedChat = null;
		lastChat = null;
		lastChatAt = 0;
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
