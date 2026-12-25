package dev.twinly.session;

import com.mojang.brigadier.context.StringRange;
import com.mojang.brigadier.suggestion.Suggestions;
import dev.twinly.TwinlyClient;
import dev.twinly.TwinlyConfig;
import dev.twinly.compat.ChatPatchesCompat;
import dev.twinly.ui.SessionAlerts;
import java.lang.ref.WeakReference;
import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.multiplayer.chat.GuiMessage;
import net.minecraft.client.multiplayer.chat.GuiMessageSource;
import net.minecraft.client.multiplayer.chat.GuiMessageTag;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.storage.LevelResource;
import org.jspecify.annotations.Nullable;

/** Owns the local history for a single connection. Only filtered messages already accepted by the HUD enter it. */
public final class SessionChat {
	private static ChatFiles storage;
	private static final Set<ChatEchoGuard> guarded = new HashSet<>();
	private final ChatEchoGuard guard = new ChatEchoGuard();
	private static final ArrayDeque<SessionChat> restoring = new ArrayDeque<>();
	private List<SavedChat> pending = List.of();
	private int next;
	// Client-thread-only generation: a slow snapshot may finish after the user clears local history.
	private static long restoreGeneration;
	private static final ChatRestoreBudget restoreBudget = new ChatRestoreBudget();
	private static @Nullable UUID verifiedSender;

	private final Session session;
	private final String owner;
	private final ChatRecall recall;
	private final String pageName;
	private ChatFiles.Page<SavedChat> archive;
	private long openedAt;

	private SessionChat(Session session) {
		this.session = session;
		if (storage == null) storage = new ChatFiles(TwinlyClient.dataDir().resolve("chat"));
		owner = ChatFiles.key("profile:" + session.user.getProfileId());
		var mc = Minecraft.getInstance();
		String context = "";
		if (LanWorld.isHost(session) || session.lanWorld != null) {
			if (mc.singleplayerServer != null) context = "world:" + mc.singleplayerServer.getWorldPath(LevelResource.ROOT).normalize();
		} else if (session.serverData != null) {
			context = "server:" + SessionEndpoint.of(session.serverData.ip);
		}
		pageName = context.isEmpty() ? "" : ChatFiles.key(owner + "/" + context) + ".jsonl";
		// Vanilla's original commands have no known owner. Only the common view may show them.
		recall = new ChatRecall(storage, owner, List.copyOf(session.ctx.chat.getRecentChat()));
	}

	static void join(Session s) {
		if (s.history != null || s.ctx.chat == null || s.closed) return;
		s.history = new SessionChat(s);
		s.history.prepareRecent();
		s.history.openArchive();
	}

	public static void sentCommand(Connection connection, String command) {
		if (!Minecraft.getInstance().isSameThread()) return;
		Session owner = SessionManager.byConnection(connection);
		if (owner == null || owner.closed || owner.connection != connection || owner.history == null) return;
		var guard = owner.history.guard;
		if (guard.observe(command, System.nanoTime())) guarded.add(guard);
	}

	void endGuard() {
		guarded.remove(guard);
		guard.clear();
	}

	private static boolean protectedLine(Session s, String visible) {
		return ChatPrivacy.sensitive(visible) || s.history != null && s.history.guard.matches(visible, System.nanoTime());
	}

	public static void shutdown() {
		restoreGeneration++;
		guarded.forEach(ChatEchoGuard::clear);
		guarded.clear();
		restoring.clear();
		if (storage != null) storage.close();
	}

	/** The detached hub row keeps its own scrollback/recall; a closed HUD never imports more lines. */
	void detachArchive() {
		restoring.remove(this);
		pending = List.of();
		next = 0;
		archive = null; // ChatFiles independently owns dirty pages until they are flushed
	}

	private void openArchive() {
		if (archive != null || pageName.isEmpty() || !ChatPatchesCompat.saveMessages()) return;
		openedAt = System.currentTimeMillis();
		archive = storage.open(pageName, SavedChat.class, SavedChat::valid, ChatPatchesCompat.messages());
		var mc = Minecraft.getInstance();
		if (ChatPatchesCompat.present() && TwinlyConfig.get().experimentalChatPatchesSwap) {
			long generation = restoreGeneration;
			long cutoff = openedAt;
			// The journal worker only sees immutable SavedChat data, never GUI components or sessions.
			archive.mapSnapshotAsync(rows -> ChatRestorePlan.of(rows, cutoff))
				.thenAcceptAsync(plan -> {
					if (generation != restoreGeneration || !canRestore()) return;
					for (SavedChat row : plan.typed()) recall.restoreTyped(row.at(), row.typed());
					queueRestore(plan.displayed());
				}, mc);
		} else {
			archive.ready().thenRunAsync(this::restore, mc);
		}
	}

	private boolean canRestore() {
		return !session.closed && session.ctx.chat != null && session.history == this && ChatPatchesCompat.saveMessages();
	}

	private void restore() {
		if (!canRestore()) return;
		var rows = archive.rows();
		// Typed entries are separate from displayed chat; preserve chronological order for Up/Down.
		for (SavedChat row : rows) {
			if (row.typed() != null) recall.restoreTyped(row.at(), row.typed());
		}
		queueRestore(rows);
	}

	private void queueRestore(List<SavedChat> rows) {
		pending = rows;
		next = rows.size();
		if (next > 0) restoring.addLast(this);
	}

	static void onSwitched() {
		if (ChatPatchesCompat.present() && TwinlyConfig.get().experimentalChatPatchesSwap) restoreBudget.onSwitch();
	}

	/** One bounded slice across all connections, newest messages first. No packet replay, logging or notifications. */
	static void tickRestore() {
		if (!guarded.isEmpty()) {
			long now = System.nanoTime();
			guarded.removeIf(guard -> guard.expire(now));
		}
		boolean gentle = restoreBudget.tick();
		if (restoring.isEmpty()) return;
		// Chat Patches filters its display by temporarily replacing the line list. Do not append below a live filter.
		if (ChatPatchesCompat.present() && Minecraft.getInstance().gui.screen() instanceof ChatScreen) return;
		var history = restoring.removeFirst();
		if (history.restoreSlice(gentle && TwinlyConfig.get().experimentalChatPatchesSwap)) restoring.addLast(history);
		else history.pending = List.of();
	}

	private boolean restoreSlice(boolean gentle) {
		var chat = session.ctx.chat;
		if (session.closed || chat == null || session.history != this || !ChatPatchesCompat.saveMessages()) return false;
		int limit = ChatPatchesCompat.messages();
		int hudLimit = ChatPatchesCompat.present() ? limit : 100;
		long start = System.nanoTime();
		for (int count = 0; next > 0 && count < ChatRestoreBudget.rowLimit(gentle); count++) {
			SavedChat row = pending.get(--next);
			if (row.at() >= openedAt || row.typed() != null) continue;
			Component text = row.component();
			var message = new GuiMessage(-10000, text, null, GuiMessageSource.SYSTEM_CLIENT, GuiMessageTag.system());
			((ChatAccess) chat).twinly$restore(message, hudLimit);
			if (!session.prependChat(new Session.ChatLine(row.at(), text, new WeakReference<>(null)), limit)) return false;
			if (System.nanoTime() - start > ChatRestoreBudget.nanosLimit(gentle)) break;
		}
		return next > 0;
	}

	public static void clearLocal() {
		restoreGeneration++;
		if (storage == null) storage = new ChatFiles(TwinlyClient.dataDir().resolve("chat"));
		restoring.clear();
		storage.clear(true);
		storage.clear(false);
		for (Session s : SessionManager.sessions()) {
			s.clearChat();
			if (s.history != null) {
				s.history.pending = List.of();
				s.history.next = 0;
				s.history.recall.clearTyped();
				s.history.prepareRecent();
			}
			if (s.ctx.chat != null) ((ChatAccess) s.ctx.chat).twinly$clearLocal();
		}
	}

	public static boolean sensitive(String text) {
		return ChatPrivacy.sensitive(text);
	}

	public static boolean maySuggest(String text) {
		return ChatPrivacy.maySuggest(text);
	}

	/** A delayed reply can describe a longer, retired command. Never apply that range to a new edit. */
	public static Suggestions forCursor(Suggestions reply, int cursor) {
		for (var entry : reply.getList()) {
			var range = entry.getRange();
			if (range.getStart() < 0 || range.getStart() > range.getEnd() || range.getEnd() > cursor)
				return new Suggestions(StringRange.at(cursor), List.of());
		}
		return reply;
	}

	public static @Nullable Session owner(ChatComponent chat) {
		Session s = SessionManager.current();
		if (s == null) s = SessionManager.active();
		return s == null || s.closed || s.ctx.chat != chat ? null : s;
	}

	public static boolean addRecent(ChatComponent chat, String value) {
		Session s = owner(chat);
		if (s == null || s.history == null) return ChatPrivacy.sensitive(value);
		s.history.remember(value);
		return true;
	}

	void remember(String value) {
		var scope = ChatPrivacy.recallScope(value);
		long at = recall.remember(value, scope);
		if (at <= 0) return;
		if (scope == ChatPrivacy.Scope.ENDPOINT && ChatPatchesCompat.saveMessages()) {
			openArchive();
			if (archive != null) archive.append(new SavedChat(at, session.id, true, List.of(), value));
		}
		prepareRecent();
	}

	public List<String> recent() {
		return recall.recent(TwinlyConfig.get().separateCommands);
	}

	public void prepareRecent() {
		if (session.ctx.chat == null) return;
		var recent = session.ctx.chat.getRecentChat();
		recent.clear();
		recent.addAll(recent());
	}

	public static void onChat(ChatComponent chat, Component message) {
		Session s = owner(chat);
		if (s == null) return;
		boolean outgoing = s.user.getProfileId().equals(verifiedSender);
		String visible = message.getString();
		// Keep the vanilla live view intact, but do not mirror a secret into the Hub, alerts or any Twinly store.
		if (protectedLine(s, visible)) return;
		boolean mention = shouldMarkMention(outgoing, visible, s.name());
		s.recordChat(message, mention, ChatPatchesCompat.messages());
		if (s.history != null && ChatPatchesCompat.saveMessages()) {
			var history = s.history;
			history.openArchive();
			if (history.archive != null) {
				SavedChat row = SavedChat.capture(s.latestChatTime(), s.id, outgoing, message, ChatPatchesCompat.present());
				if (row != null) history.archive.append(row);
			}
		}
		if (SessionManager.current() == s) {
			s.lastChat = message;
			s.lastChatAt = System.currentTimeMillis();
			if (mention) SessionAlerts.backgroundChat(s, message);
		}
	}

	public static void removed(ChatComponent chat, Component text) {
		Session s = owner(chat);
		if (s == null) return;
		var line = s.removeChat(text);
		if (line == null || s.history == null || s.history.archive == null || !ChatPatchesCompat.saveMessages()) return;
		s.history.archive.remove(row -> row.typed() == null && row.at() == line.at() && row.component().getString().equals(text.getString()));
	}

	public static String tag(ChatComponent chat, GuiMessage line, String original) {
		Session s = owner(chat);
		if (s == null) return original;
		boolean hidden = protectedLine(s, line.content().getString());
		if (line.source() == GuiMessageSource.SYSTEM_CLIENT) return hidden ? "[…]" : original;
		boolean outgoing = s.user.getProfileId().equals(verifiedSender);
		String label = s.name().replace('\r', ' ').replace('\n', ' ');
		return "[Twinly: " + label + " / сеанс " + s.id + "] [" + (outgoing ? "исходящее" : "входящее") + "] "
			+ (hidden ? "[…]" : original);
	}

	public static boolean withSender(UUID sender, BooleanSupplier action) {
		UUID previous = verifiedSender;
		verifiedSender = sender;
		try {
			return action.getAsBoolean();
		} finally {
			verifiedSender = previous;
		}
	}

	/** A delayed chat handler belongs to the connection that received it, not today's active HUD. */
	public static BooleanSupplier bindDelayed(BooleanSupplier handler) {
		Session current = SessionManager.current();
		Session owner = current == null ? SessionManager.active() : current;
		if (owner == null) return handler;
		var listener = new WeakReference<>(owner.listener());
		return () -> {
			if (owner.closed || listener.get() == null || owner.listener() != listener.get()) return false;
			if (SessionManager.current() == owner || (owner.isActive() && !SessionManager.inBackground())) return handler.getAsBoolean();
			if (SessionManager.inBackground()) return false;
			boolean[] shown = {false};
			SessionManager.runIn(owner, () -> shown[0] = handler.getAsBoolean());
			return shown[0];
		};
	}

	static boolean shouldMarkMention(boolean outgoing, String text, String name) {
		return !outgoing && TwinlyConfig.get().mentionsEnabled() && isMention(text, name);
	}

	static boolean isMention(String text, String name) {
		return MentionMatcher.matches(text, name);
	}
}
