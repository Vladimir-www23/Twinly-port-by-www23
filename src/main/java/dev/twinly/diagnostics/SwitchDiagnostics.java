package dev.twinly.diagnostics;

import java.io.BufferedWriter;
import java.io.IOException;
import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.BooleanSupplier;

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
		SLOW_PACKETS, SLOW_TASKS, SLOW_TICK, SLOW_BACKGROUND, STALL_SAMPLE,
		TRANSFER_BEGIN, TRANSFER_CONNECT, TRANSFER_BLOCKED, RESPAWN_BEGIN, WORLD_LOGIN,
		FIRST_CHUNK, FIRST_CENTER_CHUNK, CENTER_AVAILABLE, FIRST_STEADY_FRAMES, BACKGROUND_CLOSE, BACKGROUND_CLEANUP, DISCONNECT,
		MANUAL, FRAME_BATCH, LONG_FRAME, SLOW_SESSION_TICK, SLOW_BACKGROUND_PACKET,
		LIVE_SESSIONS, SESSION_STATE, SESSION_TICK, PACKETS_PER_SECOND, CHUNK_QUEUE,
		RECEIVED_BYTES, SENT_BYTES, BACKGROUND_WORK, PACK_STATE, QUIET_REMAINING_MS,
		QUIET_RELOAD_WAIT, QUIET_RELOAD_WAIT_CAP, PACK_PUSH, PACK_POP, HUD_STATE, HUD_CALLS,
		AUTO_STALL, STALL_CONTEXT, INPUT_STATE, SODIUM_VISIBLE, SLOW_VISIBILITY_SAMPLE, CLIENT_SAMPLE_UNAVAILABLE,
		PING_SENT, PING_RTT, PING_ABS_DELTA, PING_STATUS, AUTO_RTT,
		PHASE_ACQUIRE, PHASE_EXTRACT, PHASE_RENDER_TASKS, PHASE_WORLD, PHASE_GUI,
		PHASE_SUBMIT, PHASE_PRESENT, PHASE_LIMIT, HANDOVER_BEGIN, HANDOVER_END,
		SODIUM_HANDOVER, ENTITY_CULLING_HANDOVER, IMMEDIATELYFAST_HANDOVER
	}

	/** Only completed calls on the thread that drives runTick. Never a GPU or monitor timer. */
	public enum Phase {
		ACQUIRE(Kind.PHASE_ACQUIRE), EXTRACT(Kind.PHASE_EXTRACT), RENDER_TASKS(Kind.PHASE_RENDER_TASKS),
		WORLD(Kind.PHASE_WORLD), GUI(Kind.PHASE_GUI), SUBMIT(Kind.PHASE_SUBMIT),
		PRESENT(Kind.PHASE_PRESENT), LIMIT(Kind.PHASE_LIMIT);

		final Kind kind;
		Phase(Kind kind) { this.kind = kind; }
	}
	private static final Phase[] PHASES = Phase.values();

	static final long WINDOW = 2_000_000_000L;
	private static final long POLL = 100_000_000L;
	static final long TRANSITION_LIMIT = 30_000_000_000L;
	static final long CLOSE_TAIL = 60_000_000_000L;
	private static final long STALL = 250_000_000L;
	private static final long AUTO_MIN = 100_000_000L;
	private static final long STEADY = 50_000_000L;
	private static final long POLL_SESSIONS = 500_000_000L;
	public static final int MAX_SESSIONS = 16;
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
				recorder.stackAvailable = false;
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
			recorder.stackAvailable = sampler != null && sampler.isAlive();
			pollGc(true);
			lastPoll = System.nanoTime();
		}
	}

	public static synchronized int captureCount() {
		return recorder == null ? 0 : recorder.captures.size();
	}

	public static synchronized int pendingCount() {
		return recorder == null ? 0 : recorder.pending;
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

	/** Aggregate without growing the event ring at normal FPS. No retained render objects. */
	public static void finishPhase(Phase phase, long start) {
		if (start == 0 || !enabled) return;
		long end = System.nanoTime();
		synchronized (SwitchDiagnostics.class) {
			if (enabled && Thread.currentThread() == frameThread) recorder.phase(phase, start, end);
		}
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

	/** Signed process-local session ordinal only: foreground +n, background -n, unknown/global 0. */
	public static void mark(Kind kind, int value, int owner) {
		if (!enabled) return;
		synchronized (SwitchDiagnostics.class) {
			if (enabled) recorder.event(System.nanoTime(), kind, value, owner);
		}
	}

	public static void slowSession(Kind kind, long elapsed, int owner) {
		if (!enabled || elapsed < 2_000_000L) return;
		synchronized (SwitchDiagnostics.class) {
			if (!enabled) return;
			long now = System.nanoTime();
			if (now - elapsed >= recorder.started) recorder.add(now, kind, elapsed, 0, owner);
		}
	}

	public static int beginSwitch() {
		return beginSwitch(0);
	}

	public static int beginSwitch(int target) {
		if (!enabled) return 0;
		synchronized (SwitchDiagnostics.class) {
			return enabled ? recorder.begin(System.nanoTime(), Kind.SWITCH_BEGIN, target) : 0;
		}
	}

	/** A separate diagnostic window even when the user never switches accounts. */
	public static void trigger(Kind kind, int owner) {
		if (!enabled) return;
		synchronized (SwitchDiagnostics.class) {
			if (enabled) recorder.begin(System.nanoTime(), kind, owner);
		}
	}

	/** Transfer uses a new connection. Link only a transfer ConnectScreen and a new foreground join. */
	public static void connecting(boolean transfer) {
		if (!enabled) return;
		synchronized (SwitchDiagnostics.class) {
			if (enabled) recorder.connecting(System.nanoTime(), transfer);
		}
	}

	/** Called from the low-frequency client sample, including in menus. */
	public static synchronized boolean sampleDue(long backgroundNanos) {
		if (!enabled) return false;
		long now = System.nanoTime();
		if (now - recorder.lastSessions < POLL_SESSIONS) return false;
		if (recorder.lastWork >= 0 && backgroundNanos >= recorder.lastWork) {
			recorder.add(now, Kind.BACKGROUND_WORK, backgroundNanos - recorder.lastWork, 0);
		}
		recorder.lastWork = backgroundNanos;
		recorder.lastSessions = now;
		return true;
	}

	public static synchronized void session(int owner, int flags, int pps, long tick, int queued, long rx, long tx) {
		if (enabled) recorder.session(System.nanoTime(), owner, flags, pps, tick, queued, rx, tx);
	}

	/** Elapsed time of an existing, matched request. Never accept a packet key or an unpaired echo. */
	public static void matchedPong(int owner, int probeId, long sentAt, long receivedAt, long previousSent, long previousRtt) {
		if (!enabled) return;
		synchronized (SwitchDiagnostics.class) {
			if (enabled) recorder.pong(System.nanoTime(), owner, probeId, sentAt, receivedAt, previousSent, previousRtt);
		}
	}

	/** Never include measurements made before opt-in, even while still displayed on the HUD. */
	public static synchronized void pingState(int owner, boolean available, long sentAt, long replyAt, long freshNs) {
		if (enabled) recorder.pingState(System.nanoTime(), owner, available, sentAt, replyAt, freshNs);
	}

	public static void endSwitch(int id) {
		if (!enabled || id == 0) return;
		synchronized (SwitchDiagnostics.class) {
			if (enabled) recorder.end(id, System.nanoTime());
		}
	}

	/** At runTick HEAD. True means collect one low-frequency visibility sample from the client. */
	public static boolean frame() {
		return frame(0);
	}

	public static boolean frame(int foreground) {
		return frame(foreground, foreground > 0);
	}

	/** A grabbed mouse is useful context, not a prerequisite for keyboard/controller play. */
	public static boolean focusedPlay(int inputState) {
		return (inputState & ~4) == (1 | 2 | 128);
	}

	/** Only arm automatic detection while playing, never for intentional menu/idle frame caps. */
	public static boolean frame(int foreground, boolean playing) {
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
			recorder.frame(now, foreground, playing);
			return due;
		}
	}

	/**
	 * Sample a missing frame while playing, even before its automatic window can be opened.
	 * Never retain or export a stack, file, method, address, session or thread name.
	 */
	private static void watchFrames() {
		try {
			while (true) {
				Thread.sleep(125);
				Thread target;
				long start;
				synchronized (SwitchDiagnostics.class) {
					if (Thread.currentThread() != sampler || !enabled) return;
					target = frameThread;
					start = recorder.lastFrame;
					long now = System.nanoTime();
					if (target == null || start == Long.MIN_VALUE || now - start < STALL
							|| now - recorder.lastStack < STALL || !recorder.canSample(now)) continue;
					recorder.lastStack = now;
				}
				// Do not hold the recorder lock while waiting for another thread's stack.
				Thread.State state = target.getState();
				StackTraceElement[] stack = target.getStackTrace();
				int area = subsystem(stack), context = context(stack, state);
				synchronized (SwitchDiagnostics.class) {
					if (Thread.currentThread() != sampler || !enabled) return;
					long now = System.nanoTime();
					if (target == frameThread && recorder.lastFrame == start && recorder.canSample(now)) {
						recorder.add(now, Kind.STALL_SAMPLE, now - start, area);
						recorder.add(now, Kind.STALL_CONTEXT, now - start, context);
					}
				}
			}
		} catch (InterruptedException stopped) {
			Thread.currentThread().interrupt();
		} catch (RuntimeException | LinkageError unsupported) {
			// Stack inspection is optional, including when denied by the runtime.
			synchronized (SwitchDiagnostics.class) {
				if (Thread.currentThread() == sampler && enabled) recorder.stackAvailable = false;
			}
		}
	}

	/** A concurrent thread-state observation, plus evidence of a file API on the sampled stack. */
	static int context(StackTraceElement[] stack, Thread.State state) {
		int flags = switch (state) {
			case BLOCKED -> 2;
			case WAITING -> 4;
			case TIMED_WAITING -> 8;
			case RUNNABLE -> 16;
			default -> 0;
		};
		boolean imageClear = false, lockWait = false;
		for (StackTraceElement frame : stack) {
			String type = frame.getClassName();
			if (type.startsWith("java.io.File") || type.equals("java.io.RandomAccessFile")
					|| type.startsWith("sun.nio.ch.File") || type.startsWith("sun.nio.fs.")
					|| type.equals("java.nio.file.Files")) flags |= 1;
			if (type.equals("journeymap.client.model.region.ImageHolder") && frame.getMethodName().equals("clear")) imageClear = true;
			if (type.startsWith("java.util.concurrent.locks.") && (frame.getMethodName().equals("lock")
					|| frame.getMethodName().startsWith("park"))) lockWait = true;
			if (type.equals("journeymap.client.io.ThemeLoader")) flags |= 64;
			if (type.equals("journeymap.client.JourneymapClient") && frame.getMethodName().equals("reset")) flags |= 128;
		}
		if (imageClear && lockWait) flags |= 32;
		return flags;
	}

	/** First recognized subsystem on the stack. An observation, never a fault attribution. */
	static int subsystem(StackTraceElement[] stack) {
		for (StackTraceElement frame : stack) {
			String type = frame.getClassName();
			if (type.startsWith("journeymap.")) return 1;
			if (type.startsWith("net.caffeinemc.mods.sodium.")) return 2;
			if (type.startsWith("fi.dy.masa.litematica.")) return 3;
			if (type.startsWith("de.maxhenkel.voicechat.")) return 4;
			if (type.startsWith("dev.twinly.session.PackReload") || type.startsWith("net.minecraft.server.packs.")
					|| type.startsWith("net.minecraft.client.resources.")) return 8;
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

	/** Freeze exactly once on preview, even if recording continues in the background. */
	public static Report preview() {
		List<Trace> snapshots;
		synchronized (SwitchDiagnostics.class) {
			if (recorder == null || recorder.captures.isEmpty()) return null;
			snapshots = recorder.snapshots();
		}
		return new Report(snapshots);
	}

	/** The legacy entry points always export CSV alone, never a device report. */
	public static CompletableFuture<Path> exportAsync(Path gameDir) {
		Report report = preview();
		if (report == null) return CompletableFuture.failedFuture(new IOException("No events"));
		return CompletableFuture.supplyAsync(() -> {
			try {
				return report.write(gameDir);
			} catch (IOException failure) {
				throw new CompletionException(failure);
			}
		});
	}

	public static Path export(Path gameDir) throws IOException {
		Report report = preview();
		if (report == null) throw new IOException("No events");
		return report.write(gameDir);
	}

	/** Preview and writer share one lazy encoder. No giant CSV string or I/O on the UI thread. */
	public static final class Report {
		private final List<Trace> traces;
		private final List<String> head = new ArrayList<>();
		private final int lines;
		private final int partial;
		private final String stem;

		Report(List<Trace> snapshots) {
			traces = List.copyOf(snapshots);
			String version = PcSnapshot.twinlyVersion();
			Trace latest = traces.getLast();
			stem = "Twinly-" + version + "-" + latest.clock.filename(latest.start);
			head.add("# Twinly switch trace v2.2. twinly=" + version + ". No account/server identifiers, user text or packet data.");
			head.add("# Timeline per window: trigger, switch return, peak frame >=100ms (prefer focused play), peak RTT >=250ms at/after trigger.");
			head.add("# +ms = interval END relative to trigger. FG/BG = role. Longest SLOW_* >=50ms and PHASE_* in frame may overlap; not causes.");
			var summaries = traces.stream().map(TraceTimeline::of).toList();
			for (TraceTimeline summary : summaries) head.add(summary.line());
			head.add("# local_time: estimated from recording start + monotonic elapsed, including local UTC offset. Clock changes may shift it.");
			head.add("# First five columns retain v1 units. switch_id now identifies ANY trigger. offset_ns is relative to that trigger.");
			head.add("# origin_ns is relative to the oldest exported trigger. Overlaps repeat: compare origin_ns + offset_ns.");
			head.add("# session is a process-local ordinal, never an account. 0/CLIENT = global or not bound yet. Role at event time.");
			head.add("# Up to eight windows, 2s prehistory. Switch: +2s after return. Background close: +60s from trigger.");
			head.add("# AUTO_STALL: 2s before a frame gap through 2s after. Focused play, >=100ms and >=3x recent average, or >=250ms.");
			head.add("# AUTO_RTT: focused play, >=250ms and >=3x previous adjacent RTT. Existing open windows also retain spikes.");
			head.add("# Repeated spikes share auto windows (up to 30s). FRAME/LONG_FRAME value 1=interval outside uninterrupted focused play.");
			head.add("# Two strongest distinct frame gaps, latest auto RTT and ongoing close prioritized. Windows replaced since clear: "
				+ (snapshots.getLast().id - snapshots.size()) + ".");
			head.add("# Routes: reconfiguration, transfer or respawn. End 2s after first steady frames (parked: first deferred chunk), 30s cap.");
			head.add("# RESPAWN_BEGIN may also be a normal dimension change or death. TRANSFER_CONNECT links the next new foreground login only.");
			head.add("# Trigger, SWITCH_END, BACKGROUND_CLEANUP, TRANSFER_CONNECT, FIRST_CHUNK and FIRST_STEADY_FRAMES values are window IDs.");
			head.add("# WORLD_LOGIN: 1=new foreground, 0=existing or parked. FIRST_CHUNK is arrival, not mesh readiness. No new chunk is required for a switch.");
			head.add("# CENTER_AVAILABLE: 1=player chunk present in foreground client cache (~100ms poll). FIRST_CENTER_CHUNK: first hit, window ID.");
			head.add("# FIRST_STEADY_FRAMES: 3 consecutive runTick intervals <=50ms with target foreground world; not proof of terrain readiness.");
			head.add("# FRAME = runTick start-to-start. compact=true: FRAME_BATCH = peak interval/count per ~250ms, LONG_FRAME >=100ms (overlap).");
			head.add("# Compact fallback omits registry, per-chunk and sub-50ms render/phase events and uses the same milestones. ring_overflow indicates missing history.");
			head.add("# GAME_RENDER is elapsed client render call time, not GPU. RENDER_INVALIDATE is allChanged, not mesh completion.");
			head.add("# PHASE_*: elapsed client thread time during FRAME/LONG_FRAME >=100ms, at same interval end; value = completed calls.");
			head.add("# ACQUIRE = next surface texture, EXTRACT = prepare render state, RENDER_TASKS = pending render work.");
			head.add("# WORLD = renderLevel and GUI = GUI draw, both nested in GAME_RENDER. SUBMIT = frame submission.");
			head.add("# PRESENT = surface present (26.1: flipFrame including end-of-frame cleanup); LIMIT = FPS limiter.");
			head.add("# Missing phases are not zero (e.g. no surface or an unavailable hook). These are not GPU or pure wait times.");
			head.add("# GC_SAMPLE: count and aggregate JVM collection time since prior poll (~100ms), not an exact pause or timestamp.");
			head.add("# INPUT_STATE flags: 1=world+player, 2=focused, 4=mouse grabbed, 8=paused, 16=screen, 32=overlay, 64=heavy throttle, 128=advancing.");
			head.add("# ~100ms poll. VISIBLE_SECTIONS / SODIUM_VISIBLE = renderer count at poll, possibly stale. CLIENT_SAMPLE_UNAVAILABLE = poll failed.");
			head.add("# SLOW_VISIBILITY_SAMPLE = diagnostic renderer query >=2ms. VISIBILITY_UNAVAILABLE: 0=unavailable, 1=1s backoff after error or slow query.");
			head.add("# Neither renderer counts nor input state prove visible terrain, successful movement or server readiness. No GPU timing.");
			head.add("# DISCONNECT: 1=during reconfiguration. PACK_PUSH: 1=required. PACK_POP: 1=all. PACK_STACK_*: requested stack size.");
			head.add("# CHUNK_PRIORITY / CHUNK_DEFERRED / CHUNK_QUEUE: queued chunks. REGISTRY_PACKET and CONFIGURATION_FINISHED: handler returned.");
			head.add("# SWITCH_CONTEXT flags: 1=menu, 2=from host, 4=to host, 8=different dimension, 16=different endpoint, 32=reconfiguring.");
			head.add("# SLOW_* >=2ms. SLOW_BACKGROUND_PACKET measures one parked handler, SLOW_SESSION_TICK one parked tick. Timers may nest.");
			head.add("# ~500ms poll, max 16 sessions. SESSION_STATE flags: 1=connected, 2=reconfiguring, 4=host, 8=world, 16=server packs, 32=search dirty.");
			head.add("# SESSION_TICK smoothed ns; PACKETS_PER_SECOND last whole second; BACKGROUND_WORK elapsed parked ticks + handlers since poll.");
			head.add("# RECEIVED_BYTES / SENT_BYTES TCP deltas since prior session sample (duration_ns = interval, -1=unavailable, int capped).");
			head.add("# PACK_STATE flags: 1=quiet allowed, 2=busy, 4=prepared, 8=applying, 16=repeat, 32=vanilla queued. QUIET_REMAINING_MS is eligibility only.");
			head.add("# QUIET_RELOAD_WAIT is main-thread wait; WAIT_CAP means still pending. VANILLA_RELOAD_REQUEST does not mean packs applied.");
			head.add("# HUD_CALLS cumulative render invocations; HUD_STATE 0=not called, 1=off, 2=F1, 3=F3, 4=Twinly screen/chat selector, 5=no live game session, 6=submitted, 7=unfinished.");
			head.add("# PING_SENT, PING_RTT and PING_ABS_DELTA share a session-local probe number and role at send. Existing non-host requests only (~2s).");
			head.add("# PING_RTT duration: send attempt to matched pong handler (<=30s); includes server and scheduling, not pure network time.");
			head.add("# PING_ABS_DELTA duration: absolute change from previous adjacent RTT (<6s since prior reply). Missing pairs do not contribute.");
			head.add("# PING_STATUS: 0=no current sample, 1=fresh, 2=stale (>=6s), 3=no remote play connection; duration=reply age for 1/2.");
			head.add("# A missing pair may cross the window edge. rtt_samples=0 means no reply logged in this window, not 0ms. No packet-loss estimate.");
			head.add("# STALL_SAMPLE: elapsed since frame start, not additive. First recognized area after 250ms, sampled up to 2s; no stack retained.");
			head.add("# STALL_CONTEXT flags: 1=file API on stack, 2=blocked, 4=waiting, 8=timed wait, 16=runnable. Not proof of disk latency or CPU use.");
			head.add("# JourneyMap stack flags: 32=ImageHolder.clear with lock/park, 64=ThemeLoader, 128=client reset. Snapshots, not durations.");
			head.add("# Areas: 0=other, 1=JourneyMap, 2=Sodium, 3=Litematica, 4=Simple Voice Chat, 5=Twinly, 6=network, 7=rendering, 8=resources.");
			long origin = snapshots.getFirst().start;
			for (int i = 0; i < traces.size(); i++) {
				Trace trace = traces.get(i);
				int rtts = summaries.get(i).replies();
				head.add("# switch_id=" + trace.id + " trigger=" + trace.trigger + " origin_ns=" + (trace.start - origin)
					+ " complete=" + trace.reading.complete() + " finished=" + trace.finished + " timed_out=" + trace.timeout
					+ " history_short=" + trace.shortHistory + " ring_overflow=" + trace.overflow
					+ " compact=" + trace.compact + " gc_available=" + trace.gc + " stack_available=" + trace.stack
					+ " baseline_ns=" + trace.reading.baselineNs + " peak_ns=" + trace.reading.peakNs + " rtt_samples=" + rtts);
			}
			head.add("switch_id,offset_ns,kind,duration_ns,value,session,role,local_time");
			int size = head.size(), incomplete = 0;
			for (Trace trace : snapshots) {
				size += trace.data.time.length;
				if (!trace.reading.complete()) incomplete++;
			}
			lines = size;
			partial = incomplete;
		}

		public int windows() { return traces.size(); }
		public int incomplete() { return partial; }
		public int lineCount() { return lines; }

		/** Caller supplies a still-authorized device snapshot; the report itself never retains it. */
		public int lineCount(PcSnapshot pc) {
			return lines + (pc == null ? 0 : pc.lines().size());
		}

		public String line(int index) {
			return line(index, null);
		}

		public String line(int index, PcSnapshot pc) {
			return line(index, pc, null);
		}

		private String line(int index, PcSnapshot pc, TraceTime.Cursor cursor) {
			if (index > 0 && pc != null) {
				if (index <= pc.lines().size()) return pc.lines().get(index - 1);
				index -= pc.lines().size();
			}
			if (index < head.size()) return head.get(index);
			int row = index - head.size();
			for (Trace trace : traces) {
				if (row < trace.data.time.length) return row(trace, row, cursor);
				row -= trace.data.time.length;
			}
			throw new IndexOutOfBoundsException(index);
		}

		private static String row(Trace trace, int i, TraceTime.Cursor cursor) {
			Data data = trace.data;
			int owner = data.owner[i];
			String role = owner == 0 ? "CLIENT" : owner > 0 ? "FOREGROUND" : "BACKGROUND";
			return trace.id + "," + (data.time[i] - trace.start) + "," + data.kind[i]
				+ "," + data.duration[i] + "," + data.value[i] + "," + Math.abs(owner) + "," + role
				+ "," + (cursor == null ? trace.clock.event(data.time[i]) : cursor.event(trace.clock, data.time[i]));
		}

		Path write(Path gameDir) throws IOException {
			return write(gameDir, null, () -> true);
		}

		/** Stream exactly the previewed rows. Never publish a partial file or a revoked snapshot. */
		Path write(Path gameDir, PcSnapshot pc, BooleanSupplier valid) throws IOException {
			Path folder = Files.createDirectories(gameDir.resolve("logs").resolve("twinly"));
			Path temp = Files.createTempFile(folder, ".Twinly-", ".part");
			try {
				try (BufferedWriter out = Files.newBufferedWriter(temp, StandardCharsets.UTF_8)) {
					var cursor = new TraceTime.Cursor();
					int total = lineCount(pc);
					for (int i = 0; i < total; i++) {
						if ((i & 1023) == 0 && !valid.getAsBoolean()) return null;
						out.write(line(i, pc, cursor));
						out.write('\n');
					}
				}
				if (!valid.getAsBoolean()) return null;
				Path file = publish(temp, stem);
				if (valid.getAsBoolean()) return file;
				Files.deleteIfExists(file);
				return null;
			} finally {
				Files.deleteIfExists(temp);
			}
		}

		// Serialize the short final rename, not recording, preview or report encoding.
		private static synchronized Path publish(Path temp, String stem) throws IOException {
			for (int attempt = 1; attempt <= 1000; attempt++) {
				String suffix = attempt == 1 ? "" : "-" + attempt;
				try {
					return Files.move(temp, temp.resolveSibling(stem + suffix + ".csv"));
				} catch (FileAlreadyExistsException duplicate) {
					// Re-export of the same recording. Never replace the previous selection.
				}
			}
			throw new IOException("Too many exports of the same recording");
		}
	}

	public record Reading(boolean pending, boolean complete, int frames, long baselineNs, long peakNs) {
		static final Reading EMPTY = new Reading(false, false, 0, 0, 0);
		static final Reading PENDING = new Reading(true, false, 0, 0, 0);
	}

	/** Structure of arrays: no event objects while recording or while copying a window. */
	static final class Data {
		final long[] time, duration;
		final int[] value, owner;
		final Kind[] kind;

		Data(int n) {
			time = new long[n];
			duration = new long[n];
			value = new int[n];
			owner = new int[n];
			kind = new Kind[n];
		}

		void copy(Data dest, int from, int to, int count) {
			System.arraycopy(time, from, dest.time, to, count);
			System.arraycopy(duration, from, dest.duration, to, count);
			System.arraycopy(value, from, dest.value, to, count);
			System.arraycopy(owner, from, dest.owner, to, count);
			System.arraycopy(kind, from, dest.kind, to, count);
		}
	}

	static record Trace(int id, Kind trigger, long start, boolean finished, boolean timeout,
	                    boolean shortHistory, boolean overflow, boolean compact, boolean gc, boolean stack,
	                    Data data, Reading reading, TraceTime clock) {}

	private static final class Capture {
		final int id;
		final Kind trigger;
		final long start, limit, from;
		final boolean route;
		int target;
		boolean joined, firstChunk, center, steady, finished, superseded;
		long end, baseline, peak, worstGap, worstAt;
		int frames, consecutive;
		Trace trace;

		Capture(int id, Kind trigger, long start, int owner, long from) {
			this.id = id;
			this.trigger = trigger;
			this.start = start;
			this.from = from;
			this.target = Math.abs(owner);
			route = trigger == Kind.CONFIGURATION_BEGIN || trigger == Kind.TRANSFER_BEGIN || trigger == Kind.RESPAWN_BEGIN;
			joined = trigger == Kind.RESPAWN_BEGIN || trigger == Kind.SWITCH_BEGIN;
			limit = start + (trigger == Kind.BACKGROUND_CLOSE ? CLOSE_TAIL : TRANSITION_LIMIT);
			if (trigger == Kind.MANUAL || automatic()) finish(start);
		}

		boolean automatic() {
			return trigger == Kind.AUTO_STALL || trigger == Kind.AUTO_RTT;
		}

		void finish(long now) {
			end = now;
			finished = true;
		}

		long until() {
			if (!finished || trigger == Kind.BACKGROUND_CLOSE) return limit;
			return Math.min(limit, end + WINDOW);
		}

		boolean open(long now) {
			return trace == null && now <= until();
		}
	}

	/** Two shared rings, not a per-window copy on every event. Capacities are powers of two. */
	private static final class Ring {
		final Data data;
		final int mask;
		int first, size;
		long overwrittenThrough = Long.MIN_VALUE;

		Ring(int capacity) {
			data = new Data(capacity);
			mask = capacity - 1;
		}

		void add(long now, Kind kind, long elapsed, int value, int owner) {
			int i = (first + size) & mask;
			if (size == data.time.length) {
				overwrittenThrough = data.time[first];
				first = (first + 1) & mask;
			} else size++;
			data.time[i] = now;
			data.duration[i] = elapsed;
			data.kind[i] = kind;
			data.value[i] = value;
			data.owner[i] = owner;
		}

		void baseline(Capture c) {
			long total = 0;
			for (int j = size - 1; j >= 0; j--) {
				int i = (first + j) & mask;
				if (data.time[i] < c.from) break;
				if (data.kind[i] != Kind.FRAME) continue;
				c.frames++;
				total += data.duration[i];
			}
			if (c.frames > 0) c.baseline = total / c.frames;
		}

		// All hook timestamps are taken under the same lock. Do not walk the entire
		// ring on the render thread for each window in a long recording.
		private int bound(long timestamp, boolean after) {
			int lo = 0, hi = size;
			while (lo < hi) {
				int mid = (lo + hi) >>> 1;
				long t = data.time[(first + mid) & mask];
				if (t < timestamp || (after && t == timestamp)) lo = mid + 1;
				else hi = mid;
			}
			return lo;
		}

		Data between(long from, long until) {
			int skip = bound(from, false), end = bound(until, true);
			int pos = (first + skip) & mask, n = end - skip;
			int firstPart = Math.min(n, data.time.length - pos);
			Data result = new Data(n);
			data.copy(result, pos, 0, firstPart);
			data.copy(result, 0, firstPart, n - firstPart);
			return result;
		}
	}

	/** Called only under our lock. Clock supplied by the hooks, deterministic in offline tests. */
	static final class Recorder {
		// A full minute can include sixteen sessions and their network samples.
		static final int SIZE = 32768, COMPACT_SIZE = 32768;
		private final ArrayList<Capture> captures = new ArrayList<>(LIMIT);
		private Ring live, compact;
		private TraceTime clock;
		private long started, lastFrame, lastStack, lastSessions, lastWork;
		private int nextId, pending, transfer, connecting;
		private long batchStart, batchPeak;
		private int batchCount;
		private final int[] owners = new int[MAX_SESSIONS];
		private final long[] received = new long[MAX_SESSIONS], sent = new long[MAX_SESSIONS], sampled = new long[MAX_SESSIONS];
		private int slot;
		private final long[] phaseNs = new long[PHASES.length];
		private final int[] phaseCalls = new int[PHASES.length];
		private long usual;
		private boolean playing;
		boolean gcAvailable, stackAvailable;

		void start(long now) {
			start(now, TraceTime.now(now));
		}

		void start(long now, TraceTime anchor) {
			clock = anchor;
			started = batchStart = lastStack = now;
			lastSessions = now - POLL_SESSIONS;
			lastWork = -1;
			live = new Ring(SIZE);
			compact = new Ring(COMPACT_SIZE);
			pending = transfer = connecting = batchCount = slot = 0;
			batchPeak = 0;
			lastFrame = Long.MIN_VALUE;
			playing = false;
			gcAvailable = false;
			stackAvailable = true;
			usual = 0;
			java.util.Arrays.fill(owners, 0);
			java.util.Arrays.fill(phaseNs, 0);
			java.util.Arrays.fill(phaseCalls, 0);
		}

		void stop() {
			for (Capture c : captures) if (c.trace == null) c.trace = freeze(c, false);
			live = compact = null;
			pending = 0;
		}

		boolean canSample(long now) {
			return now - lastFrame <= WINDOW && (playing || activeAt(now));
		}

		boolean activeAt(long now) {
			if (pending == 0) return false;
			for (int i = 0; i < captures.size(); i++) if (captures.get(i).open(now)) return true;
			return false;
		}

		int begin(long now) {
			return begin(now, Kind.SWITCH_BEGIN, 0);
		}

		/** Keep two distinct severe gameplay gaps, latest auto RTT and manual, and ongoing close.
		 * Several overlapping switch/route traces may contain the exact same frame. */
		private Capture victim(long now, Kind incoming) {
			Capture manual = null, close = null, worst = null, runnerUp = null, network = null;
			for (Capture c : captures) {
				if (incoming != Kind.MANUAL && c.trigger == Kind.MANUAL) manual = c;
				if (incoming != Kind.AUTO_RTT && c.trigger == Kind.AUTO_RTT) network = c;
				if (incoming != Kind.BACKGROUND_CLOSE && c.trigger == Kind.BACKGROUND_CLOSE && c.open(now)) close = c;
				if (c.worstGap == 0 || (worst != null && c.worstAt == worst.worstAt)) continue;
				if (worst == null || c.worstGap > worst.worstGap) {
					runnerUp = worst;
					worst = c;
				} else if (runnerUp == null || c.worstGap > runnerUp.worstGap) runnerUp = c;
			}
			for (Capture c : captures) {
				if (c != manual && c != close && c != network && c != worst && c != runnerUp) return c;
			}
			return captures.getFirst();
		}

		int begin(long now, Kind kind, int owner) {
			if (captures.size() == LIMIT) {
				Capture victim = victim(now, kind);
				captures.remove(victim);
				if (victim.trace == null) pending--;
			}
			long from = (kind == Kind.AUTO_STALL ? lastFrame : now) - WINDOW;
			Capture c = new Capture(++nextId, kind, now, owner, from);
			if (c.route) {
				// Re-entry on one connection cannot finish its predecessor's milestones.
				for (Capture prev : captures) {
					if (prev.open(now) && prev.route && !prev.finished && prev.target == c.target) prev.superseded = true;
				}
			}
			if (kind == Kind.TRANSFER_BEGIN && owner >= 0) {
				transfer = c.id;
				connecting = 0;
			}
			live.baseline(c);
			captures.add(c);
			pending++;
			add(now, kind, 0, c.id, owner);
			return c.id;
		}

		void end(int id, long now) {
			for (Capture c : captures) {
				if (c.id != id || c.finished || c.trigger != Kind.SWITCH_BEGIN || !c.open(now)) continue;
				c.finish(now);
				add(now, Kind.SWITCH_END, now - c.start, c.id, c.target);
				break;
			}
		}

		void connecting(long now, boolean isTransfer) {
			connecting = isTransfer ? transfer : 0;
			transfer = 0;
			if (connecting != 0) add(now, Kind.TRANSFER_CONNECT, 0, connecting, 0);
		}

		void event(long now, Kind kind, int value, int owner) {
			if (kind != Kind.BACKGROUND_CLEANUP) add(now, kind, 0, value, owner);
			if (pending == 0 || owner == 0) return;
			boolean login = kind == Kind.WORLD_LOGIN;
			boolean chunk = kind == Kind.CHUNK_FOREGROUND || kind == Kind.CHUNK_DEFERRED;
			boolean cleanup = kind == Kind.BACKGROUND_CLEANUP;
			boolean center = kind == Kind.CENTER_AVAILABLE && value == 1;
			if (!login && !chunk && !cleanup && !center) return;
			for (int i = 0; i < captures.size(); i++) {
				Capture c = captures.get(i);
				if (!c.open(now) || c.superseded) continue;
				if (login && value == 1 && owner > 0 && c.id == connecting) {
					c.target = owner;
					c.joined = true;
					continue;
				}
				if (c.target != Math.abs(owner)) continue;
				if (cleanup && c.trigger == Kind.BACKGROUND_CLOSE && !c.finished) {
					c.finish(now);
					add(now, kind, now - c.start, c.id, owner);
				} else if (login && c.trigger == Kind.CONFIGURATION_BEGIN && !c.firstChunk) {
					c.joined = true;
				} else if (center && c.joined && !c.center && (c.route || c.finished)) {
					c.center = true;
					add(now, Kind.FIRST_CENTER_CHUNK, now - c.start, c.id, owner);
				} else if (chunk && c.joined && !c.firstChunk && (c.route || (owner > 0 && c.finished))) {
					c.firstChunk = true;
					add(now, Kind.FIRST_CHUNK, now - c.start, c.id, owner);
					if (c.route && owner < 0) c.finish(now);
				}
			}
			if (login && value == 1 && owner > 0) connecting = 0;
		}

		void session(long now, int owner, int flags, int pps, long tick, int queued, long rx, long tx) {
			if (owner == 0) return;
			add(now, Kind.SESSION_STATE, 0, flags, owner);
			add(now, Kind.SESSION_TICK, tick, 0, owner);
			add(now, Kind.PACKETS_PER_SECOND, 0, pps, owner);
			add(now, Kind.CHUNK_QUEUE, 0, queued, owner);
			int id = Math.abs(owner);
			int i = 0;
			while (i < MAX_SESSIONS && owners[i] != id) i++;
			boolean known = i < MAX_SESSIONS;
			if (!known) {
				i = slot;
				slot = (slot + 1) % MAX_SESSIONS;
				owners[i] = id;
			}
			long elapsed = known ? now - sampled[i] : 0;
			add(now, Kind.RECEIVED_BYTES, elapsed, delta(known ? received[i] : -1, rx), owner);
			add(now, Kind.SENT_BYTES, elapsed, delta(known ? sent[i] : -1, tx), owner);
			received[i] = rx;
			sent[i] = tx;
			sampled[i] = now;
		}

		private static int delta(long before, long after) {
			return before < 0 || after < before ? -1 : (int) Math.min(Integer.MAX_VALUE, after - before);
		}

		void pingState(long now, int owner, boolean available, long sentAt, long replyAt, long freshNs) {
			boolean known = available && sentAt >= started && replyAt >= sentAt && replyAt <= now;
			int status = !available ? 3 : !known ? 0 : now - replyAt < freshNs ? 1 : 2;
			add(now, Kind.PING_STATUS, known ? now - replyAt : 0, status, owner);
		}

		void pong(long now, int owner, int probe, long sentAt, long receivedAt, long previousSent, long previousRtt) {
			if (sentAt < started || receivedAt < sentAt || receivedAt > now) return;
			long elapsed = receivedAt - sentAt;
			boolean adjacent = previousRtt >= 0 && previousSent >= started;
			if (adjacent && elapsed >= STALL && elapsed >= 3 * previousRtt && playing && now - lastFrame <= WINDOW) {
				spike(now, Kind.AUTO_RTT, owner);
			}
			add(now, Kind.PING_RTT, elapsed, probe, owner);
			if (adjacent) add(now, Kind.PING_ABS_DELTA, Math.abs(elapsed - previousRtt), probe, owner);
		}

		private void spike(long now, Kind kind, int owner) {
			if (!activeAt(now)) {
				begin(now, kind, owner);
				return;
			}
			// Keep the tail after a cluster, but never perpetually extend a capture.
			for (Capture c : captures) if (c.automatic() && c.open(now)) c.finish(now);
		}

		void add(long now, Kind kind, long elapsed, int value) {
			add(now, kind, elapsed, value, 0);
		}

		void add(long now, Kind kind, long elapsed, int value, int owner) {
			live.add(now, kind, elapsed, value, owner);
			// Keep milestones and the slow tail even at high FPS or during a chunk burst.
			switch (kind) {
				case FRAME, CHUNK_FOREGROUND, CHUNK_DEFERRED, REGISTRY_PACKET -> { return; }
				case GAME_RENDER, SLOW_PACKETS, SLOW_TASKS, SLOW_TICK, SLOW_BACKGROUND,
						SLOW_SESSION_TICK, SLOW_BACKGROUND_PACKET, CHUNK_REPLAY -> {
					if (elapsed < STEADY) return;
				}
				default -> {}
			}
			compact.add(now, kind, elapsed, value, owner);
		}

		void phase(Phase phase, long start, long end) {
			if (lastFrame == Long.MIN_VALUE || start < lastFrame || end < start) return;
			int i = phase.ordinal();
			phaseNs[i] += end - start;
			phaseCalls[i]++;
		}

		void frame(long now) {
			frame(now, 0);
		}

		void frame(long now, int foreground) {
			frame(now, foreground, foreground > 0);
		}

		void frame(long now, int foreground, boolean inGame) {
			long previous = lastFrame;
			long elapsed = previous == Long.MIN_VALUE ? 0 : now - previous;
			boolean uninterrupted = playing && inGame;
			playing = inGame;
			// A relative gate avoids filling all slots on consistently slow clients.
			boolean spike = uninterrupted && elapsed >= AUTO_MIN && (elapsed >= STALL || usual > 0 && elapsed >= 3 * usual);
			if (spike) spike(now, Kind.AUTO_STALL, foreground);
			if (!uninterrupted) usual = 0;
			else usual = usual == 0 ? Math.min(elapsed, STALL) : usual + (Math.min(elapsed, STALL) - usual) / 16;
			if (previous != Long.MIN_VALUE) {
				int flags = uninterrupted ? 0 : 1;
				add(now, Kind.FRAME, elapsed, flags, foreground);
				batchCount++;
				batchPeak = Math.max(batchPeak, elapsed);
				if (elapsed >= POLL) compact.add(now, Kind.LONG_FRAME, elapsed, flags, foreground);
				// Phase totals share the frame end timestamp, including compact fallback. On
				// smooth frames they cost no extra ring entries, nor any per-call allocations.
				for (int i = 0; i < PHASES.length; i++) {
					if (elapsed >= AUTO_MIN && phaseCalls[i] > 0) {
						add(now, PHASES[i].kind, phaseNs[i], phaseCalls[i], foreground);
					}
					phaseNs[i] = 0;
					phaseCalls[i] = 0;
				}
				if (now - batchStart >= STALL) {
					compact.add(now, Kind.FRAME_BATCH, batchPeak, batchCount, 0);
					batchStart = now;
					batchPeak = batchCount = 0;
				}
			}
			lastFrame = now;
			if (pending == 0) return;
			for (int i = 0; i < captures.size(); i++) {
				Capture c = captures.get(i);
				if (c.trace != null) continue;
				if (now <= c.limit && previous != Long.MIN_VALUE) {
					c.frames++;
					c.peak = Math.max(c.peak, elapsed);
					if (spike && elapsed > c.worstGap) {
						c.worstGap = elapsed;
						c.worstAt = now;
					}
					if (!c.steady && !c.superseded && ((c.route && c.firstChunk && !c.finished)
							|| (c.trigger == Kind.SWITCH_BEGIN && c.finished))) {
						c.consecutive = foreground > 0 && c.target == foreground && elapsed <= STEADY
							? c.consecutive + 1 : 0;
						if (c.consecutive == 3) {
							c.steady = true;
							add(now, Kind.FIRST_STEADY_FRAMES, now - c.start, c.id, foreground);
							if (c.route) c.finish(now);
						}
					}
				}
				if (now < c.until()) continue;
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
			long from = c.from;
			boolean summarized = live.overwrittenThrough >= from
				&& (c.route || c.trigger == Kind.BACKGROUND_CLOSE || c.automatic() || c.worstGap > 0);
			Ring source = summarized ? compact : live;
			// The first resumed frame can cross the natural +2s boundary, never the hard limit.
			Data data = source.between(from, c.limit);
			boolean overflow = source.overwrittenThrough >= from;
			boolean shortHistory = started > from;
			boolean timeout = elapsed && (!c.finished || (c.trigger != Kind.BACKGROUND_CLOSE && c.end + WINDOW > c.limit));
			boolean full = elapsed && !timeout && !overflow && !shortHistory;
			Reading reading = new Reading(false, full, c.frames, c.baseline, c.peak);
			return new Trace(c.id, c.trigger, c.start, c.finished, timeout, shortHistory, overflow, summarized, gcAvailable, stackAvailable, data, reading, clock);
		}
	}
}
