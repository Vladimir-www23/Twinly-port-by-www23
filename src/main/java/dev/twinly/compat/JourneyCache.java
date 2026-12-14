package dev.twinly.compat;

import dev.twinly.session.Session;
import dev.twinly.session.SessionManager;
import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.lang.ref.WeakReference;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.LinkedHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import org.jspecify.annotations.Nullable;

/**
 * Memoize only the parse of JourneyMap's currently selected waypoint file.
 * Never choose a map directory, retain a live map object, skip a save or cache verification reads.
 */
public final class JourneyCache {
	private static final int OWNER_LIMIT = 4, FILE_LIMIT = 512 * 1024, TAG_LIMIT = 2 * 1024 * 1024;
	private static final boolean QA = Boolean.getBoolean("twinly.qa.jmCache");
	private static final boolean DISABLED = QA && Boolean.getBoolean("twinly.qa.noDataCache");
	private static final LinkedHashMap<Integer, Scope> scopes = new LinkedHashMap<>(8, 0.75f, true);
	private static volatile Object mapEpoch = new Object();
	private static long hits, misses, rejects, evictions, micros;

	private JourneyCache() {}

	/** An ID can arrive after login, even without a dimension change. Never touch game state on a network thread. */
	public static void worldIdChanged() {
		mapEpoch = new Object();
	}

	public static void forget(int id) {
		Scope old = scopes.remove(id);
		if (old != null) {
			old.data = null;
			if (QA) log("forget", id);
		}
	}

	static Scope scopeFor(int owner, Object listener, Object level, Object dimension) {
		Scope scope = scopes.get(owner);
		if (scope != null && scope.matches(listener, level, dimension)) return scope;
		if (scope != null) forget(owner);
		if (scopes.size() >= OWNER_LIMIT) {
			scopes.pollFirstEntry();
			evictions++;
		}
		scope = new Scope(listener, level, dimension);
		scopes.put(owner, scope);
		return scope;
	}

	public static @Nullable CompoundTag read(Path path) throws IOException {
		Minecraft mc = Minecraft.getInstance();
		if (DISABLED || mc == null || !mc.isSameThread() || SessionManager.inBackground()) return WaypointNbt.read(path);
		Session s = SessionManager.active();
		if (s == null || !s.isPlayable() || mc.level == null || s.connection == null || !s.connection.isConnected()
				|| mc.getConnection() == null || s.listener() != mc.getConnection()) return WaypointNbt.read(path);
		Scope scope = scopeFor(s.id, mc.getConnection(), mc.level, mc.level.dimension());
		long start = QA ? System.nanoTime() : 0;
		try {
			return scope.read(path);
		} finally {
			if (QA) {
				micros += (System.nanoTime() - start) / 1000;
				log("read", s.id);
			}
		}
	}

	private record Data(Path path, byte[] bytes, CompoundTag tag, int weight) {}

	static final class Scope {
		private final WeakReference<Object> listener, level;
		private final Object dimension, epoch;
		private @Nullable Data data;

		Scope(Object listener, Object level, Object dimension) {
			this.listener = new WeakReference<>(listener);
			this.level = new WeakReference<>(level);
			this.dimension = dimension;
			this.epoch = mapEpoch;
		}

		boolean matches(Object listener, Object level, Object dimension) {
			return epoch == mapEpoch && this.listener.refersTo(listener) && this.level.refersTo(level)
					&& this.dimension.equals(dimension);
		}

		@Nullable CompoundTag read(Path path) throws IOException {
			// JourneyMap decides which file is authoritative, including while a proxy's World ID is pending.
			// Read it anew. Even equal timestamps, sizes and server addresses are not a cache key.
			Data old = data;
			data = null;
			if (!Files.exists(path)) return null;
			if (Files.size(path) > FILE_LIMIT || epoch != mapEpoch) return WaypointNbt.read(path);
			byte[] bytes;
			try (var in = Files.newInputStream(path)) {
				bytes = in.readNBytes(FILE_LIMIT + 1);
			}
			if (bytes.length > FILE_LIMIT || epoch != mapEpoch) return WaypointNbt.read(path);
			if (old != null && path.equals(old.path) && Arrays.equals(bytes, old.bytes)) {
				hits++;
				data = old;
				return old.tag.copy();
			}
			if (old != null) rejects++;
			misses++;
			try (var in = new DataInputStream(new ByteArrayInputStream(bytes))) {
				CompoundTag parsed = NbtIo.read(in, NbtAccounter.unlimitedHeap());
				int weight = parsed.sizeInBytes();
				if (weight > 0 && weight <= TAG_LIMIT && epoch == mapEpoch) data = new Data(path, bytes, parsed.copy(), weight);
				return parsed;
			}
		}
	}

	private static void log(String event, int id) {
		System.out.println("TWINLY_JM_CACHE event=" + event + " owner=" + id + " " + stats());
	}

	/** Opt-in synthetic tests. Tag size is an estimate, not the process's private memory. */
	public static String stats() {
		if (!QA) return "off";
		long bytes = 0;
		for (Scope s : scopes.values()) {
			if (s.data != null) bytes += s.data.weight + s.data.bytes.length;
		}
		return "dataHit=" + hits + " dataMiss=" + misses + " rejects=" + rejects + " evictions=" + evictions
			+ " bytes=" + bytes + " owners=" + scopes.size() + " dataMicros=" + micros;
	}
}
