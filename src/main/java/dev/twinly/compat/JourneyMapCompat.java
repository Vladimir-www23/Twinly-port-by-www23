package dev.twinly.compat;

import dev.twinly.TwinlyClient;
import dev.twinly.TwinlyConfig;
import dev.twinly.session.LanWorld;
import dev.twinly.session.Session;
import dev.twinly.session.SessionManager;
import java.io.File;
import java.lang.ref.WeakReference;
import java.nio.file.Path;
import java.util.Objects;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.RejectedExecutionException;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.level.Level;
import org.jspecify.annotations.Nullable;

/**
 * JourneyMap has one mapping controller. Its periodic monitor compares dimension keys, not server
 * identities: changing from one Overworld to another doesn't normally reopen the indexed cache.
 * Let JourneyMap choose every directory and restart itself. Never rewrite paths or stop its IO pool.
 */
public final class JourneyMapCompat implements CompatModule {
	static final JourneyMapCompat MODULE = new JourneyMapCompat();

	/** Implemented by the optional client mixin, using JourneyMap's native public lifecycle. */
	public interface Client {
		Boolean isMapping();
		// The beta for 26.1 predates import suspension. Stable versions implement this themselves.
		default boolean isMappingSuspended() { return false; }
		void stopMapping();
		@Nullable String getCurrentWorldId();
		void setCurrentWorldId(@Nullable String id);
	}

	public interface Region {
		@Nullable Path twinly$dimensionFolder();
	}

	/** Data decoded from disk or imported never goes through the live client factory. */
	public interface Origin {
		void twinly$tagLiveMap(@Nullable Path directory);
		boolean twinly$acceptsFolder(Path cacheFolder);
	}

	public static void tagSnapshot(@Nullable Object sample, Level source) {
		if (!(sample instanceof Origin tag) || !(source instanceof ClientLevel)) return;
		// A single account now may be parked by the time an IO worker picks up this chunk.
		Binding live = binding;
		tag.twinly$tagLiveMap(live != null && live.owns(source) ? live.directory() : null);
	}

	public static boolean destinationAgrees(boolean liveSample, @Nullable Path directory, Path cacheFolder) {
		// Untagged imports follow native rules. An unverified live sample is never an import.
		return !liveSample || (directory != null && directory.equals(cacheFolder.getParent()));
	}

	public interface Writer {
		void flushToDiskAsync(boolean force);
		void twinly$enqueue(Runnable done);
	}

	/** Native image writes and this marker use the same serial queue. The game thread never waits. */
	static final class Drain implements Runnable {
		private final Writer writer;
		private final long start;
		private volatile boolean finished;
		private boolean retried;

		Drain(Writer writer, long start) {
			this.writer = writer;
			this.start = start;
		}

		void enqueue() {
			try {
				writer.twinly$enqueue(this);
			} catch (RejectedExecutionException rejected) {
				TwinlyClient.LOGGER.warn("JourneyMap writer rejected the save marker. Waiting before reopening the map.");
			}
		}

		@Override
		public void run() {
			finished = true;
		}

		boolean pending(long now) {
			if (finished) return false;
			// Lost marker: ask once more. Stuck writer: do NOT treat a timeout as proof of a
			// completed save. Playing and switching still work while the map waits to restart.
			if (!retried && now - start >= 3_000_000_000L) {
				retried = true;
				enqueue();
			}
			return !finished;
		}
	}

	/** One immutable snapshot; never consult Minecraft's temporary background fields on a map worker. */
	record Binding(WeakReference<Object> level, Path directory, WeakReference<LocalPlayer> player, boolean shared) {
		Binding(Object owner, Path directory, @Nullable LocalPlayer player, boolean shared) {
			this(new WeakReference<>(owner), directory, new WeakReference<>(player), shared);
		}

		// A background save can detach the last OTHER session while the integrated server is
		// still alive. Keep this binding until the mapper closes, not just until that detach.
		boolean needsGuard() {
			return shared || SessionManager.sessions().size() > 1;
		}

		boolean owns(@Nullable Object source) {
			return source != null && level.refersTo(source);
		}

		boolean accepts(@Nullable Object owner, @Nullable Path destination) {
			return owns(owner) && directory.equals(destination);
		}
	}

	private static final WeakHashMap<ClientPacketListener, String> ids = new WeakHashMap<>();
	private static @Nullable Client client;
	private static volatile @Nullable Binding binding;
	private static boolean switching;
	private static @Nullable Writer flushing;
	private static @Nullable Drain drain;
	private static final JourneyMapResumeWindow resumeWindow = new JourneyMapResumeWindow();

	private JourneyMapCompat() {}

	@Override
	public Set<String> namespaces() {
		return Set.of();
	}

	public static void attached(Client api) {
		client = api;
	}

	public static void opened(Path chunkDirectory) {
		Minecraft mc = Minecraft.getInstance();
		if (!mc.isSameThread() || mc.level == null || SessionManager.inBackground()) return;
		Path folder = chunkDirectory.getParent();
		binding = folder == null ? null : new Binding(mc.level, folder, mc.player,
			SessionManager.sessions().size() > 1 || LanWorld.remoteContext(mc));
	}

	/**
	 * An async mapper can run during another account's login, when Minecraft.player is null.
	 * Prove the original owner once per job, not independently for each coordinate read. If
	 * its listener has already changed, let the next scheduled job use the new binding.
	 */
	private record Area(File folder, ClientLevel level, LocalPlayer player) {}

	private static final ThreadLocal<Area> worker = new ThreadLocal<>();

	public static void runTask(Runnable job) {
		Binding live = binding;
		if (live == null || !live.needsGuard()) {
			job.run();
			return;
		}
		Path folder = live.directory().getParent();
		// A respawn can replace the player object but keep the same live world. Never use
		// Minecraft's temporary player from a different world, even at identical coordinates.
		LocalPlayer observed = Minecraft.getInstance().player;
		LocalPlayer owner = observed != null && live.owns(observed.level()) ? observed : live.player().get();
		if (folder == null || owner == null) return;
		ClientPacketListener listener = owner.connection;
		ClientLevel level = listener.getLevel();
		Session session = SessionManager.byListener(listener);
		if (level == null || owner.level() != level || !live.owns(level)
				|| session == null || session.closed || session.listener() != listener || live != binding) return;
		Area previous = worker.get();
		try {
			worker.set(new Area(folder.toFile(), level, owner));
			job.run();
		} finally {
			if (previous == null) worker.remove();
			else worker.set(previous);
		}
	}

	public static @Nullable File selectedWorld() {
		Area area = worker.get();
		return area == null ? null : area.folder();
	}

	public static @Nullable LocalPlayer selectedPlayer(@Nullable LocalPlayer observed) {
		Area area = worker.get();
		return area == null ? observed : area.player();
	}

	public static @Nullable ClientLevel selectedLevel(@Nullable ClientLevel observed) {
		Area area = worker.get();
		return area == null ? observed : area.level();
	}

	private static void stopForSwitch(Client api) {
		if (!Boolean.TRUE.equals(api.isMapping())) return;
		switching = true;
		Writer writer;
		try {
			api.stopMapping();
			writer = flushing;
		} finally {
			flushing = null;
			switching = false;
		}
		if (writer == null) return;
		// The initial flush runs *before* JM finishes shutting down its mapping tasks. Ask JM
		// to include late changes too; it coalesces writes already queued for a given texture.
		writer.flushToDiskAsync(true);
		Drain mark = new Drain(writer, System.nanoTime());
		drain = mark;
		mark.enqueue();
	}

	public static void flushing(Writer queue) {
		if (switching && Minecraft.getInstance().isSameThread()) flushing = queue;
	}

	public static boolean postponeStart() {
		Minecraft mc = Minecraft.getInstance();
		if (!mc.isSameThread()) return false;
		// The optional timing window NEVER overrides the mandatory writer barrier.
		if (drain != null) {
			if (drain.pending(System.nanoTime())) return true;
			drain = null;
		}
		if (!resumeWindow.armed()) return false;
		if (!TwinlyConfig.get().experimentalJourneyMapSwap) {
			resumeWindow.clear();
			return false;
		}
		Session owner = SessionManager.active();
		return owner != null && !SessionManager.inBackground()
			&& resumeWindow.hold(owner.id, mc.level, owner.deferredChunks(), System.nanoTime());
	}

	/** Optional screen waits only for this target's scheduled native start, never for an unrelated
	 * writer. The screen's existing 900 ms deadline still applies if JourneyMap is busy/disabled.
	 */
	public static boolean experimentalHandoverPending() {
		if (!TwinlyConfig.get().experimentalSwapHandover || !TwinlyConfig.get().experimentalJourneyMapSwap
				|| client == null || !resumeWindow.armed()) return false;
		Minecraft mc = Minecraft.getInstance();
		Session selected = SessionManager.active();
		return mc.isSameThread() && !SessionManager.inBackground() && selected != null && !selected.closed
			&& resumeWindow.owns(selected.id, mc.level);
	}

	public static void stopped() {
		binding = null;
	}

	public static boolean accept(@Nullable Level source, Object region) {
		Binding live = binding;
		if (live == null || !live.needsGuard() || !(region instanceof Region r)) return true;
		return live.accepts(source, r.twinly$dimensionFolder());
	}

	/** Login/respawn may assign a server-specific id before a parked session has ever been visible. */
	public static boolean backgroundId(@Nullable String value) {
		if (!Minecraft.getInstance().isSameThread()) return false;
		Session parked = SessionManager.current();
		if (parked == null) return false;
		remember(parked, value);
		return true;
	}

	private static void remember(Session session, @Nullable String value) {
		ClientPacketListener listener = session.listener();
		if (listener == null) return;
		if (value == null) ids.remove(listener);
		else ids.put(listener, value);
	}

	private static boolean sameMap(Session from, Session to, @Nullable String id) {
		if (from.serverData == null || to.serverData == null || LanWorld.isHost(from) || LanWorld.isHost(to)) return false;
		if (from.level() == null || to.level() == null) return false;
		return from.level().dimension().equals(to.level().dimension())
			&& Objects.equals(from.serverData.ip, to.serverData.ip)
			&& Objects.equals(from.serverData.name, to.serverData.name)
			&& Objects.equals(id, ids.get(to.listener()));
	}

	@Override
	public void beforeSwitch(@Nullable Session prev, Session target) {
		resumeWindow.clear();
		Client api = client;
		if (api == null || prev == null || api.isMappingSuspended()) return;
		String id = api.getCurrentWorldId();
		remember(prev, id);
		Binding old = binding;
		if (old != null && old.level().refersTo(prev.level()) && sameMap(prev, target, id)) {
			// Another player in the very same world: don't flush, reload settings or rebuild textures.
			binding = new Binding(target.level(), old.directory(), target.player(), true);
			return;
		}
		stopForSwitch(api);
		// Do not replay chunks or start/stop JourneyMap here. Only allow native retry
		// to fall after deferred terrain on the screen-bound session has begun to settle.
		if (TwinlyConfig.get().experimentalJourneyMapSwap && target.deferredChunks() > 0 && target.level() != null) {
			resumeWindow.arm(target.id, target.level(), System.nanoTime());
		}
		if (id != null && LanWorld.isHost(target)) api.setCurrentWorldId(null);
	}

	@Override
	public void afterSwitch(Session target) {
		Client api = client;
		if (api == null || api.isMappingSuspended() || LanWorld.isHost(target)) return;
		String desired = ids.get(target.listener());
		if (!Objects.equals(desired, api.getCurrentWorldId())) api.setCurrentWorldId(desired);
	}

	@Override
	public void onPark(Session session) {
		resumeWindow.clear();
		Client api = client;
		if (api == null || api.isMappingSuspended()) return;
		remember(session, api.getCurrentWorldId());
		stopForSwitch(api);
		if (api.getCurrentWorldId() != null) api.setCurrentWorldId(null);
	}

	@Override
	public void onSessionClosed(Session session) {
		resumeWindow.closed(session.id);
		ids.remove(session.listener());
	}

	@Override
	public void onForegroundDisconnect() {
		resumeWindow.clear();
	}
}
