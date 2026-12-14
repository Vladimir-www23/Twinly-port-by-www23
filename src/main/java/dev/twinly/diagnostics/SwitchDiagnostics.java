package dev.twinly.diagnostics;

import java.io.BufferedWriter;
import java.io.IOException;
import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

/**
 * Opt-in flight recorder. The API deliberately accepts no strings, accounts, packets or paths as
 * telemetry. The hot path is a volatile read when off, primitive ring writes when recording.
 * Only export() performs I/O; stopping freezes even unfinished captures for later export.
 */
public final class SwitchDiagnostics {
	public enum Kind {
		FRAME, GAME_RENDER, SWITCH_BEGIN, SWITCH_END, WORLD_ENGINE_UPDATE, SEARCH_REBUILD,
		CHUNK_PRIORITY, CHUNK_DEFERRED, CHUNK_FOREGROUND, CHUNK_REPLAY, VISIBLE_SECTIONS,
		VISIBILITY_UNAVAILABLE, RENDER_INVALIDATE, REGISTRY_PACKET, CONFIGURATION_FINISHED,
		PACK_STACK_KEPT, PACK_STACK_CHANGED, VANILLA_RELOAD_REQUEST,
		QUIET_RELOAD_BEGIN, QUIET_RELOAD_APPLY, QUIET_RELOAD_SUCCESS, QUIET_RELOAD_FAILURE,
		GC_SAMPLE, GC_UNAVAILABLE, SWITCH_CONTEXT, CONFIGURATION_BEGIN,
		SLOW_PACKETS, SLOW_TASKS, SLOW_TICK, SLOW_BACKGROUND, STALL_SAMPLE
	}

	static final long WINDOW = 2_000_000_000L;
	private static final long POLL = 100_000_000L;
	private static final long STALL = 500_000_000L;
	private static Thread sampler;
	private static Thread frameThread;
	static final int LIMIT = 8;
	private static volatile boolean enabled;
	private static Recorder recorder;
	private static GarbageCollectorMXBean[] collectors;
	private static long lastPoll, lastCount, lastMillis;

	private SwitchDiagnostics() {}

	public static boolean enabled() {
		return enabled;
	}

	public static synchronized void setEnabled(boolean on) {
		if (on == enabled) return;
		if (on) {
			// Query once, at opt-in, not when a switch or a frame is in progress.
			try {
				collectors = ManagementFactory.getGarbageCollectorMXBeans().toArray(GarbageCollectorMXBean[]::new);
			} catch (RuntimeException | LinkageError unavailable) {
				collectors = null;
			}
			if (recorder == null) recorder = new Recorder();
			recorder.start(System.nanoTime());
			pollGc(true);
			lastPoll = System.nanoTime();
			enabled = true;
			try {
				sampler = Thread.ofPlatform().name("Twinly diagnostics").daemon(true)
					.inheritInheritableThreadLocals(false).start(SwitchDiagnostics::watchFrames);
			} catch (RuntimeException | LinkageError unsupported) {
				// Per-phase timers still work on runtimes that restrict thread creation.
				sampler = null;
			}
		} else {
			enabled = false;
			if (sampler != null) sampler.interrupt();
			sampler = null;
			frameThread = null;
			recorder.stop();
			collectors = null;
		}
	}

	public static synchronized void clear() {
		recorder = null;
		if (enabled) {
			recorder = new Recorder();
			recorder.start(System.nanoTime());
			pollGc(true);
			lastPoll = System.nanoTime();
		}
	}

	public static synchronized int captureCount() {
		return recorder == null ? 0 : recorder.captures.size();
	}

	public static synchronized Reading latest() {
		if (recorder == null || recorder.captures.isEmpty()) return Reading.EMPTY;
		Capture c = recorder.captures.getLast();
		return c.trace == null ? Reading.PENDING : c.trace.reading;
	}

	public static long startTimer() {
		return enabled ? System.nanoTime() : 0;
	}

	public static void finishTimer(Kind kind, long start) {
		if (start != 0 && enabled) record(kind, start, 0);
	}

	/** Ignore cheap calls instead of filling the ring with a marker per phase per frame. */
	public static void finishSlowTimer(Kind kind, long start) {
		if (start != 0 && enabled && System.nanoTime() - start >= 2_000_000L) record(kind, start, 0);
	}

	public static void mark(Kind kind) {
		if (enabled) record(kind, 0, 0);
	}

	public static void mark(Kind kind, int value) {
		if (enabled) record(kind, 0, value);
	}

	private static synchronized void record(Kind kind, long start, int value) {
		if (!enabled || (start != 0 && start < recorder.started)) return;
		long now = System.nanoTime();
		recorder.add(now, kind, start == 0 ? 0 : now - start, value);
	}

	public static int beginSwitch() {
		if (!enabled) return 0;
		synchronized (SwitchDiagnostics.class) {
			return enabled ? recorder.begin(System.nanoTime()) : 0;
		}
	}

	public static void endSwitch(int id) {
		if (!enabled || id == 0) return;
		synchronized (SwitchDiagnostics.class) {
			if (enabled) recorder.end(id, System.nanoTime());
		}
	}

	/** At runTick HEAD. True means collect one low-frequency visibility sample from the client. */
	public static boolean frame() {
		if (!enabled) return false;
		synchronized (SwitchDiagnostics.class) {
			if (!enabled) return false;
			long now = System.nanoTime();
			boolean due = now - lastPoll >= POLL;
			if (due) {
				lastPoll = now;
				pollGc(false);
			}
			frameThread = Thread.currentThread();
			recorder.frame(now);
			return due;
		}
	}

	/**
	 * One opt-in sampler, only inspecting a missing frame inside an unfinished switch window.
	 * Never retain or export a stack, file, method, address, session or thread name.
	 */
	private static void watchFrames() {
		try {
			while (true) {
				Thread.sleep(250);
				Thread target;
				long start;
				synchronized (SwitchDiagnostics.class) {
					if (Thread.currentThread() != sampler || !enabled) return;
					target = frameThread;
					start = recorder.lastFrame;
					if (target == null || recorder.pending == 0 || start == Long.MIN_VALUE
							|| System.nanoTime() - start < STALL) continue;
				}
				// Do not hold the recorder lock while waiting for another thread's stack.
				int area = subsystem(target.getStackTrace());
				synchronized (SwitchDiagnostics.class) {
					if (Thread.currentThread() != sampler || !enabled) return;
					if (target == frameThread && recorder.lastFrame == start && recorder.pending != 0) {
						long now = System.nanoTime();
						recorder.add(now, Kind.STALL_SAMPLE, now - start, area);
					}
				}
			}
		} catch (InterruptedException stopped) {
			Thread.currentThread().interrupt();
		} catch (RuntimeException | LinkageError unsupported) {
			// Stack inspection is optional, including when denied by the runtime.
		}
	}

	/** First recognized subsystem on the stack. An observation, never a fault attribution. */
	static int subsystem(StackTraceElement[] stack) {
		for (StackTraceElement frame : stack) {
			String type = frame.getClassName();
			if (type.startsWith("journeymap.")) return 1;
			if (type.startsWith("net.caffeinemc.mods.sodium.")) return 2;
			if (type.startsWith("fi.dy.masa.litematica.")) return 3;
			if (type.startsWith("de.maxhenkel.voicechat.")) return 4;
			if (type.startsWith("dev.twinly.")) return 5;
			if (type.startsWith("net.minecraft.network.") || type.startsWith("io.netty.")) return 6;
			if (type.startsWith("net.minecraft.client.renderer.") || type.startsWith("com.mojang.blaze3d.")) return 7;
		}
		return 0;
	}

	// Cumulative JVM-wide counters: these are deltas over a polling interval, NOT pause timestamps.
	private static void pollGc(boolean initial) {
		if (collectors == null && !initial) return;
		try {
			if (collectors != null && collectors.length > 0) {
				long count = 0, millis = 0;
				boolean supported = false;
				for (GarbageCollectorMXBean bean : collectors) {
					long n = bean.getCollectionCount(), ms = bean.getCollectionTime();
					if (n < 0 || ms < 0) continue;
					count += n;
					millis += ms;
					supported = true;
				}
				if (supported) {
					if (!initial && count >= lastCount && millis >= lastMillis) {
						recorder.add(lastPoll, Kind.GC_SAMPLE, (millis - lastMillis) * 1_000_000L, (int) (count - lastCount));
					}
					lastCount = count;
					lastMillis = millis;
					recorder.gcAvailable = true;
					return;
				}
			}
		} catch (RuntimeException | LinkageError unavailable) {
			// Management extensions can be absent on compact runtimes.
		}
		collectors = null;
		recorder.gcAvailable = false;
		recorder.add(initial ? recorder.started : lastPoll, Kind.GC_UNAVAILABLE, 0, 0);
	}

	/** Capture the selected windows now; file I/O must never stall a rendering frame. */
	public static CompletableFuture<Path> exportAsync(Path gameDir) {
		List<Trace> snapshots;
		synchronized (SwitchDiagnostics.class) {
			if (recorder == null || recorder.captures.isEmpty()) {
				return CompletableFuture.failedFuture(new IOException("No switches"));
			}
			snapshots = recorder.snapshots();
		}
		return CompletableFuture.supplyAsync(() -> {
			try {
				return write(gameDir, snapshots);
			} catch (IOException failure) {
				throw new CompletionException(failure);
			}
		});
	}

	/** Explicit action only. Never export the rolling prehistory on its own. */
	public static Path export(Path gameDir) throws IOException {
		List<Trace> snapshots;
		synchronized (SwitchDiagnostics.class) {
			if (recorder == null || recorder.captures.isEmpty()) throw new IOException("No switches");
			snapshots = recorder.snapshots();
		}
		return write(gameDir, snapshots);
	}

	static Path write(Path gameDir, List<Trace> snapshots) throws IOException {
		Path folder = Files.createDirectories(gameDir.resolve("logs").resolve("twinly"));
		Path file = Files.createTempFile(folder, "switch-", ".csv");
		try (BufferedWriter out = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
			out.write("# Twinly switch trace v1. Correlation only, not a cause. No account or server identifiers.\n");
			out.write("# Times are monotonic; offset_ns = sample/end relative to SWITCH_BEGIN; FRAME = runTick start-to-start.\n");
			out.write("# Window: 2s before switch through first completed frame at least 2s after return. Overlaps repeat.\n");
			out.write("# GAME_RENDER is elapsed client render call time, not GPU. RENDER_INVALIDATE is allChanged, not mesh completion.\n");
			out.write("# GC_SAMPLE: value = JVM-wide collection count delta; duration = aggregate reported ms converted to ns since prior poll (~100ms). Not a pause or exact instant.\n");
			out.write("# VISIBLE_SECTIONS counts vanilla sections only; VISIBILITY_UNAVAILABLE means unsupported renderer. No Sodium worker or GPU timing.\n");
			out.write("# CHUNK_PRIORITY / CHUNK_DEFERRED: queued chunk count. REGISTRY_PACKET: handler returned. VANILLA_RELOAD_REQUEST is not an applied pack.\n");
			out.write("# SWITCH_BEGIN / SWITCH_END value: local ordinal. Other unused numeric fields are zero.\n");
			out.write("# SWITCH_CONTEXT flags: 1=from menu, 2=from integrated host, 4=to integrated host, 8=different dimension, 16=different endpoint, 32=reconfiguration in progress.\n");
			out.write("# CONFIGURATION_BEGIN: server requested configuration. SLOW_*: elapsed >=2ms; packets, tasks, client tick and background tick are measured separately. Timers may nest.\n");
			out.write("# STALL_SAMPLE: elapsed since frame start, not additional time; first recognized subsystem on a sampled client stack after 500ms. No stack content retained.\n");
			out.write("# Areas: 0=other, 1=JourneyMap, 2=Sodium, 3=Litematica, 4=Simple Voice Chat, 5=Twinly, 6=network, 7=rendering. Sampling does not establish causation.\n");
			for (Trace trace : snapshots) {
				out.write("# switch_id=" + trace.id + " complete=" + trace.reading.complete()
					+ " finished=" + trace.finished + " history_short=" + trace.shortHistory
					+ " ring_overflow=" + trace.overflow + " gc_available=" + trace.gc + "\n");
			}
			out.write("switch_id,offset_ns,kind,duration_ns,value\n");
			for (Trace trace : snapshots) {
				Data data = trace.data;
				for (int i = 0; i < data.time.length; i++) {
					out.write(trace.id + "," + (data.time[i] - trace.start) + "," + data.kind[i]
						+ "," + data.duration[i] + "," + data.value[i] + "\n");
				}
			}
		} catch (IOException failure) {
			Files.deleteIfExists(file);
			throw failure;
		}
		return file;
	}

	public record Reading(boolean pending, boolean complete, int frames, long baselineNs, long peakNs) {
		static final Reading EMPTY = new Reading(false, false, 0, 0, 0);
		static final Reading PENDING = new Reading(true, false, 0, 0, 0);
	}

	/** Structure of arrays: no event objects while recording or while copying a window. */
	static final class Data {
		final long[] time, duration;
		final int[] value;
		final Kind[] kind;

		Data(int n) {
			time = new long[n];
			duration = new long[n];
			value = new int[n];
			kind = new Kind[n];
		}

		void copy(Data dest, int from, int to, int count) {
			System.arraycopy(time, from, dest.time, to, count);
			System.arraycopy(duration, from, dest.duration, to, count);
			System.arraycopy(value, from, dest.value, to, count);
			System.arraycopy(kind, from, dest.kind, to, count);
		}
	}

	static record Trace(int id, long start, boolean finished, boolean shortHistory, boolean overflow,
	                    boolean gc, Data data, Reading reading) {}

	private static final class Capture {
		final int id;
		final long start;
		long end;
		Trace trace;

		Capture(int id, long start) {
			this.id = id;
			this.start = start;
		}
	}

	/** Called only under our lock. Clock supplied by the hooks, deterministic in offline tests. */
	static final class Recorder {
		static final int SIZE = 32768;
		private static final int MASK = SIZE - 1;
		private final ArrayDeque<Capture> captures = new ArrayDeque<>(LIMIT);
		private Data live;
		private long started, lastFrame, overwrittenThrough;
		private int first, size, nextId, pending;
		boolean gcAvailable;

		void start(long now) {
			started = now;
			live = new Data(SIZE);
			first = size = pending = 0;
			lastFrame = overwrittenThrough = Long.MIN_VALUE;
		}

		void stop() {
			for (Capture c : captures) if (c.trace == null) c.trace = freeze(c, false);
			live = null;
			pending = 0;
		}

		int begin(long now) {
			if (captures.size() == LIMIT && captures.removeFirst().trace == null) pending--;
			Capture c = new Capture(++nextId, now);
			captures.add(c);
			pending++;
			add(now, Kind.SWITCH_BEGIN, 0, c.id);
			return c.id;
		}

		void end(int id, long now) {
			for (Capture c : captures) {
				if (c.id != id || c.trace != null) continue;
				c.end = now;
				add(now, Kind.SWITCH_END, now - c.start, c.id);
				break;
			}
		}

		void add(long now, Kind kind, long elapsed, int value) {
			int i = (first + size) & MASK;
			if (size == SIZE) {
				overwrittenThrough = live.time[first];
				first = (first + 1) & MASK;
			} else size++;
			live.time[i] = now;
			live.duration[i] = elapsed;
			live.kind[i] = kind;
			live.value[i] = value;
		}

		void frame(long now) {
			if (lastFrame != Long.MIN_VALUE) add(now, Kind.FRAME, now - lastFrame, 0);
			lastFrame = now;
			if (pending == 0) return;
			// A bounded queue keeps closely spaced switches independent. No per-frame list copies.
			for (Capture c : captures) {
				if (c.trace != null || now - (c.end != 0 ? c.end : c.start) < WINDOW) continue;
				c.trace = freeze(c, true);
				pending--;
			}
		}

		List<Trace> snapshots() {
			ArrayList<Trace> result = new ArrayList<>(captures.size());
			for (Capture c : captures) result.add(c.trace == null ? freeze(c, false) : c.trace);
			return result;
		}

		private Trace freeze(Capture c, boolean elapsed) {
			long from = c.start - WINDOW;
			int skip = 0;
			while (skip < size && live.time[(first + skip) & MASK] < from) skip++;
			int pos = (first + skip) & MASK, n = size - skip;
			int firstPart = Math.min(n, SIZE - pos);
			Data data = new Data(n);
			live.copy(data, pos, 0, firstPart);
			live.copy(data, 0, firstPart, n - firstPart);
			long total = 0, peak = 0;
			int pre = 0, count = 0;
			for (int i = 0; i < n; i++) {
				if (data.kind[i] != Kind.FRAME) continue;
				count++;
				if (data.time[i] <= c.start) {
					total += data.duration[i];
					pre++;
				} else peak = Math.max(peak, data.duration[i]);
			}
			boolean overflow = overwrittenThrough >= from;
			boolean shortHistory = started > from;
			boolean full = elapsed && c.end != 0 && !overflow && !shortHistory;
			Reading reading = new Reading(false, full, count, pre > 0 ? total / pre : 0, peak);
			return new Trace(c.id, c.start, c.end != 0, shortHistory, overflow, gcAvailable, data, reading);
		}
	}
}
