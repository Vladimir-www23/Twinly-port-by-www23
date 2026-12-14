package dev.twinly.session;

import dev.twinly.diagnostics.SwitchDiagnostics;
import dev.twinly.diagnostics.SwitchDiagnostics.Kind;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.regex.Pattern;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.resources.server.DownloadedPackSource;
import net.minecraft.client.resources.server.PackLoadFeedback;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.common.ServerboundResourcePackPacket;
import net.minecraft.network.protocol.common.ServerboundResourcePackPacket.Action;
import net.minecraft.util.Util;
import org.jspecify.annotations.Nullable;

/** Manages per-session server resource packs on top of Minecraft's single global pack stack. */
public final class ServerPacks {
	public record Pack(URL url, @Nullable String hash, boolean required) {
		// Same file: same SHA-1, or same URL text when there is no hash (URL.equals resolves hosts).
		@Override
		public boolean equals(Object o) {
			if (!(o instanceof Pack p)) return false;
			if (hash != null && p.hash != null) return hash.equalsIgnoreCase(p.hash);
			return hash == null && p.hash == null && url.toExternalForm().equals(p.url.toExternalForm());
		}

		@Override
		public int hashCode() {
			return hash != null ? hash.toLowerCase(Locale.ROOT).hashCode() : url.toExternalForm().hashCode();
		}
	}

	/** Answer stages per pack ({@link Session#packStage}). FINAL also means "Twinly owns the rest". */
	static final int ACCEPTED = 1, DOWNLOADED = 2, FINAL = 3;

	private static final Pattern SHA1 = Pattern.compile("^[a-fA-F0-9]{40}$");

	private record Answer(Session session, Connection connection, UUID id, Action action, long at) {}

	/** Packs of a vanilla join still in configuration, before Twinly knows the session. */
	private static final Map<Connection, LinkedHashMap<UUID, Pack>> PENDING = Collections.synchronizedMap(new WeakHashMap<>());
	/** What the global pack stack holds right now. */
	private static final LinkedHashMap<UUID, Pack> APPLIED = new LinkedHashMap<>();
	/** Server address of the account whose packs are in the stack. */
	private static @Nullable String appliedServer;
	/** Answers Twinly sends a little later, client thread only. */
	private static final List<Answer> SCHEDULED = new ArrayList<>();

	private static final PackLoadFeedback FEEDBACK = new PackLoadFeedback() {
		@Override
		public void reportUpdate(UUID id, Update update) {
			Session s = target(id);
			if (s == null) return;
			int stage = update == Update.ACCEPTED ? ACCEPTED : DOWNLOADED;
			if (s.packStage.getOrDefault(id, 0) >= stage) return;
			send(s.connection, id, update == Update.ACCEPTED ? Action.ACCEPTED : Action.DOWNLOADED);
			s.packStage.put(id, stage);
		}

		@Override
		public void reportFinalResult(UUID id, FinalResult result) {
			Session s = target(id);
			if (s == null) return;
			send(s.connection, id, switch (result) {
				case APPLIED -> Action.SUCCESSFULLY_LOADED;
				case DOWNLOAD_FAILED -> Action.FAILED_DOWNLOAD;
				case DECLINED -> Action.DECLINED;
				case DISCARDED -> Action.DISCARDED;
				case ACTIVATION_FAILED -> Action.FAILED_RELOAD;
			});
			s.packStage.put(id, FINAL);
			if (result != FinalResult.APPLIED) {
				// Not loaded: do not bring it back on the next switch.
				s.packs.remove(id);
				APPLIED.remove(id);
			}
		}

		private @Nullable Session target(UUID id) {
			Session s = SessionManager.active();
			if (s == null || s.closed || !s.packs.containsKey(id) || s.packStage.getOrDefault(id, 0) >= FINAL) return null;
			return s;
		}
	};

	private ServerPacks() {}

	/**
	 * Client thread, before vanilla handles a push. Returns true if vanilla must not see it
	 * (Twinly answered for the account).
	 */
	public static boolean onPush(Connection connection, UUID id, URL url, @Nullable String hash, boolean required, @Nullable ServerData server) {
		// Vanilla ignores anything but a SHA-1 too.
		Pack pack = new Pack(url, hash != null && SHA1.matcher(hash).matches() ? hash : null, required);
		Session s = SessionManager.byConnection(connection);
		SwitchDiagnostics.mark(Kind.PACK_PUSH, required ? 1 : 0, SessionDiagnostics.owner(s));
		if (s == null) {
			PENDING.computeIfAbsent(connection, c -> new LinkedHashMap<>()).put(id, pack);
			// Vanilla join in configuration: vanilla handles it, Twinly only remembers.
			APPLIED.put(id, pack);
			appliedServer = server != null ? server.ip : null;
			return false;
		}
		// A new push (also a repeat of a known one) wants a fresh answer.
		cancel(s, id);
		s.packStage.remove(id);
		if (SessionManager.isBackground(s) || pack.equals(APPLIED.get(id))) {
			// Background: the stack belongs to the account on screen. On screen: already loaded.
			respond(s, connection, id, pack, server, 0);
			return true;
		}
		s.packs.put(id, pack);
		APPLIED.put(id, pack);
		appliedServer = s.serverAddress();
		return false;
	}

	/** Client thread, before vanilla handles a pop. Returns true if vanilla must not see it. */
	public static boolean onPop(Connection connection, @Nullable UUID id) {
		Session s = SessionManager.byConnection(connection);
		SwitchDiagnostics.mark(Kind.PACK_POP, id == null ? 1 : 0, SessionDiagnostics.owner(s));
		if (s == null) {
			Map<UUID, Pack> pending = PENDING.get(connection);
			if (pending != null) {
				if (id == null) pending.clear();
				else pending.remove(id);
			}
			if (id == null) APPLIED.clear();
			else APPLIED.remove(id);
			return false;
		}
		// Vanilla sends nothing back for a pop. Only this account's packs leave the stack: it
		// may hold the same pack loaded for another account on this server.
		boolean onScreen = s == SessionManager.active();
		DownloadedPackSource source = Minecraft.getInstance().getDownloadedPackSource();
		for (UUID removed : id == null ? List.copyOf(s.packs.keySet()) : List.of(id)) {
			cancel(s, removed);
			s.packStage.remove(removed);
			if (s.packs.remove(removed) == null) continue;
			if (onScreen && APPLIED.remove(removed) != null) source.popPack(removed);
		}
		return true;
	}

	/** A vanilla join became a session: it owns the packs vanilla is loading for it. */
	static void adopt(Session s, Connection connection) {
		Map<UUID, Pack> pending = PENDING.remove(connection);
		if (pending == null || pending.isEmpty()) return;
		s.packs.putAll(pending);
		for (UUID id : pending.keySet()) s.packStage.put(id, FINAL); // vanilla answers these itself
		appliedServer = s.serverAddress();
	}

	/** The world went away: vanilla dropped every server pack. */
	static void onWorldClosed() {
		PackReload.onWorldClosed();
		APPLIED.clear();
		appliedServer = null;
	}

	/** Puts the packs of the session now on screen into the global stack. */
	static void onSwitch(@Nullable Session prev, Session target) {
		DownloadedPackSource source = Minecraft.getInstance().getDownloadedPackSource();
		source.packFeedback = FEEDBACK;

		if (prev != null && !prev.closed && prev.connection != null) {
			for (Map.Entry<UUID, Pack> e : List.copyOf(prev.packs.entrySet())) {
				int stage = prev.packStage.getOrDefault(e.getKey(), 0);
				if (stage < FINAL) respond(prev, prev.connection, e.getKey(), e.getValue(), prev.serverData, stage);
			}
		}

		Map<UUID, Pack> wanted = target.packs;
		boolean keep = wanted.isEmpty()
			? APPLIED.isEmpty() || Objects.equals(appliedServer, target.serverAddress())
			: List.copyOf(APPLIED.entrySet()).equals(List.copyOf(wanted.entrySet()));
		SwitchDiagnostics.mark(keep ? Kind.PACK_STACK_KEPT : Kind.PACK_STACK_CHANGED, wanted.size(), target.id);
		if (!keep) {
			// The reload this causes runs without the loading screen (PackReload).
			PackReload.allowQuiet();
			var before = List.copyOf(APPLIED.entrySet());
			var after = List.copyOf(wanted.entrySet());
			int common = 0;
			while (common < before.size() && common < after.size() && before.get(common).equals(after.get(common))) common++;
			for (int i = before.size() - 1; i >= common; i--) {
				UUID id = before.get(i).getKey();
				source.popPack(id);
				APPLIED.remove(id);
			}
			if (common < after.size()) {
				source.allowServerPacks();
				for (var e : after.subList(common, after.size())) {
					source.pushPack(e.getKey(), e.getValue().url(), e.getValue().hash());
					APPLIED.put(e.getKey(), e.getValue());
				}
			}
		}
		if (!APPLIED.isEmpty()) appliedServer = target.serverAddress();
		else appliedServer = null;

		// Like a vanilla join: new pushes on screen follow this server's pack setting.
		ServerData.ServerPackStatus status = target.serverData != null ? target.serverData.getResourcePackStatus() : ServerData.ServerPackStatus.PROMPT;
		if (status == ServerData.ServerPackStatus.ENABLED) source.allowServerPacks();
		else if (status == ServerData.ServerPackStatus.DISABLED) source.rejectServerPacks();
	}

	/** Client tick: sends answers that are due. */
	public static void tick() {
		if (SCHEDULED.isEmpty()) return;
		long now = Util.getMillis();
		for (Iterator<Answer> it = SCHEDULED.iterator(); it.hasNext(); ) {
			Answer a = it.next();
			Session s = a.session();
			if (s.closed || s.connection != a.connection() || !a.connection().isConnected() || !s.packs.containsKey(a.id())) {
				it.remove();
			} else if (now >= a.at()) {
				a.connection().send(new ServerboundResourcePackPacket(a.id(), a.action()));
				it.remove();
			}
		}
	}

	/** Sends delayed responses for background/leaving accounts. */
	private static void respond(Session s, Connection c, UUID id, Pack pack, @Nullable ServerData server, int from) {
		s.packStage.put(id, FINAL);
		ServerData.ServerPackStatus status = server != null ? server.getResourcePackStatus() : ServerData.ServerPackStatus.PROMPT;
		if (!pack.required() && status == ServerData.ServerPackStatus.DISABLED) {
			s.packs.remove(id);
			send(c, id, Action.DECLINED);
			return;
		}
		s.packs.put(id, pack);
		if (from < ACCEPTED) send(c, id, Action.ACCEPTED);
		ThreadLocalRandom random = ThreadLocalRandom.current();
		long at = Util.getMillis() + 300 + random.nextInt(500);
		if (from < DOWNLOADED) SCHEDULED.add(new Answer(s, c, id, Action.DOWNLOADED, at));
		SCHEDULED.add(new Answer(s, c, id, Action.SUCCESSFULLY_LOADED, at + 1200 + random.nextInt(1300)));
	}

	private static void cancel(Session s, UUID id) {
		SCHEDULED.removeIf(a -> a.session() == s && a.id().equals(id));
	}

	private static void send(@Nullable Connection c, UUID id, Action action) {
		if (c != null && c.isConnected()) c.send(new ServerboundResourcePackPacket(id, action));
	}
}
