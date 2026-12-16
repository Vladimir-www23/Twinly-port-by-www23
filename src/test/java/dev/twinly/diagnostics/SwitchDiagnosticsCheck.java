package dev.twinly.diagnostics;

import dev.twinly.diagnostics.SwitchDiagnostics.Kind;
import dev.twinly.diagnostics.SwitchDiagnostics.Recorder;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

/** Standalone regression tests. No client, real account, network or game directory needed. */
public final class SwitchDiagnosticsCheck {
	private static final long SECOND = 1_000_000_000L;

	private static void check(boolean value, String message) {
		if (!value) throw new AssertionError(message);
	}

	public static void main(String[] args) throws Exception {
		check(!SwitchDiagnostics.enabled(), "must start disabled");
		check(!SwitchDiagnostics.frame() && SwitchDiagnostics.beginSwitch() == 0, "off hooks");
		check(SwitchDiagnostics.startTimer() == 0 && SwitchDiagnostics.captureCount() == 0, "off data");
		StackTraceElement other = new StackTraceElement("example.Private", "privateCall", "Secret.java", 3);
		StackTraceElement map = new StackTraceElement("journeymap.client.Test", "test", "Test.java", 5);
		check(SwitchDiagnostics.subsystem(new StackTraceElement[]{other}) == 0, "unknown frames anonymized");
		check(SwitchDiagnostics.subsystem(new StackTraceElement[]{other, map}) == 1, "map classification");
		check(SwitchDiagnostics.subsystem(new StackTraceElement[0]) == 0, "no stack");
		SwitchDiagnostics.trigger(Kind.TRANSFER_BEGIN, 1);
		SwitchDiagnostics.trigger(Kind.BACKGROUND_CLOSE, -2);
		check(SwitchDiagnostics.captureCount() == 0 && SwitchDiagnostics.pendingCount() == 0, "off triggers");
		windows();
		noSwap();
		transfer();
		closeTail();
		streamSamples();
		bounds();
		focusedAndIdle();
		automatic();
		network();
		stackSignals();
		crowdedTail();
		export();
		System.out.println("Switch diagnostics checks passed");
	}

	private static void windows() {
		Recorder r = new Recorder();
		r.start(0);
		r.frame(SECOND / 2);
		r.frame(SECOND);
		r.frame(2 * SECOND);
		int a = r.begin(3 * SECOND);
		r.add(3 * SECOND + 1, Kind.CHUNK_PRIORITY, 0, 11);
		r.add(3 * SECOND + 2, Kind.PACK_STACK_KEPT, 0, 0);
		r.end(a, 3 * SECOND + 3);
		r.frame(4 * SECOND);
		int b = r.begin(4 * SECOND + 1);
		r.end(b, 4 * SECOND + 2);
		r.frame(5 * SECOND);
		check(!r.snapshots().getFirst().reading().complete(), "wait for two seconds from switch return");
		r.frame(5 * SECOND + 3);
		var first = r.snapshots().getFirst();
		check(first.reading().complete() && first.reading().frames() == 5, "full window");
		check(first.reading().baselineNs() == 750_000_000L && first.reading().peakNs() == 2 * SECOND, "frame stats");
		check(first.data().time[0] == SECOND, "left boundary");
		check(Arrays.asList(first.data().kind).containsAll(java.util.List.of(Kind.CHUNK_PRIORITY, Kind.PACK_STACK_KEPT)), "markers");
		check(!r.snapshots().getLast().reading().complete(), "overlap independent");
		r.frame(6 * SECOND + 2);
		check(r.snapshots().getLast().reading().complete() && r.snapshots().getFirst() == first, "immutable snapshot");
		r.stop();
		r.start(8 * SECOND);
		r.begin(8 * SECOND + 1);
		r.stop();
		check(r.snapshots().size() == 3 && !r.snapshots().getLast().finished(), "interrupted trace preserved");
	}

	private static int find(SwitchDiagnostics.Trace trace, Kind kind, int value, int owner) {
		var data = trace.data();
		for (int i = 0; i < data.time.length; i++) {
			if (data.kind[i] == kind && data.value[i] == value && data.owner[i] == owner) return i;
		}
		return -1;
	}

	private static void noSwap() {
		Recorder r = new Recorder();
		r.start(0);
		long t = 3 * SECOND;
		r.frame(t - 1, 1);
		int front = r.begin(t, Kind.CONFIGURATION_BEGIN, 1);
		r.event(t + 1, Kind.CHUNK_FOREGROUND, 0, 1); // previous world
		r.event(t + 2, Kind.CENTER_AVAILABLE, 1, 1);
		int back = r.begin(t + 3, Kind.CONFIGURATION_BEGIN, -2);
		r.event(t + 4, Kind.CONFIGURATION_FINISHED, 0, -2);
		r.event(t + 5, Kind.WORLD_LOGIN, 0, -2);
		r.event(t + 6, Kind.CHUNK_DEFERRED, 7, -2);
		r.frame(t + 3 * SECOND, 1);
		var first = r.snapshots().getFirst();
		check(!first.finished() && !first.reading().complete(), "slow no-swap transition stays open");
		check(find(first, Kind.FIRST_CHUNK, front, 1) < 0 && find(first, Kind.FIRST_CENTER_CHUNK, front, 1) < 0,
			"old and other session chunks cannot finish foreground");
		check(find(first, Kind.FIRST_CHUNK, back, -2) >= 0 && r.snapshots().getLast().reading().complete(),
			"parked route complete on deferred chunk without display");
		t += 4 * SECOND;
		r.event(t, Kind.CONFIGURATION_FINISHED, 0, 1);
		r.event(t + 1, Kind.WORLD_LOGIN, 0, 1);
		r.event(t + 2, Kind.CHUNK_FOREGROUND, 0, 1);
		r.event(t + 3, Kind.CENTER_AVAILABLE, 0, 1);
		r.frame(t + 4, 1);
		r.frame(t + 5, 1);
		r.frame(t + 6, 1);
		r.frame(t + 7, 2); // wrong foreground resets the streak
		r.frame(t + 8, 1);
		r.frame(t + 9, 1);
		check(!r.snapshots().getFirst().finished(), "steady frames must be consecutive on same world");
		r.frame(t + 10, 1);
		r.event(t + 11, Kind.CENTER_AVAILABLE, 1, 1);
		r.frame(t + 2 * SECOND + 10, 1);
		first = r.snapshots().getFirst();
		check(first.reading().complete() && find(first, Kind.FIRST_STEADY_FRAMES, front, 1) >= 0, "steady + trailing frames");
		check(find(first, Kind.FIRST_CENTER_CHUNK, front, 1) > find(first, Kind.FIRST_CHUNK, front, 1),
			"cache availability is recorded separately");
		check(!Arrays.asList(first.data().kind).contains(Kind.SWITCH_BEGIN), "no fake swap");

		r.begin(t + 3 * SECOND, Kind.RESPAWN_BEGIN, 1);
		r.frame(t + 3 * SECOND + SwitchDiagnostics.TRANSITION_LIMIT, 1);
		var expired = r.snapshots().getLast();
		check(expired.timeout() && !expired.finished() && !expired.reading().complete(), "missing route is bounded");
		check(!r.activeAt(t + 34 * SECOND), "no sampler after timeout");
	}

	private static void transfer() {
		Recorder r = new Recorder();
		r.start(0);
		long t = 3 * SECOND;
		int id = r.begin(t, Kind.TRANSFER_BEGIN, 1);
		r.connecting(t + 1, true);
		r.event(t + 2, Kind.WORLD_LOGIN, 0, -2);
		r.event(t + 3, Kind.CHUNK_DEFERRED, 10, -2);
		r.event(t + 4, Kind.WORLD_LOGIN, 1, 3);
		r.event(t + 5, Kind.CHUNK_FOREGROUND, 0, 3);
		for (int i = 6; i <= 9; i++) r.frame(t + i, 3);
		r.frame(t + 2 * SECOND + 9, 3);
		var trace = r.snapshots().getFirst();
		check(trace.reading().complete() && find(trace, Kind.TRANSFER_BEGIN, id, 1) >= 0, "transfer without switch");
		check(find(trace, Kind.FIRST_CHUNK, id, 3) >= 0 && find(trace, Kind.FIRST_CHUNK, id, -2) < 0,
			"transfer follows only new foreground ordinal");

		t += 4 * SECOND;
		int cancelled = r.begin(t, Kind.TRANSFER_BEGIN, 3);
		r.connecting(t + 1, true);
		r.connecting(t + 2, false);
		r.event(t + 3, Kind.WORLD_LOGIN, 1, 4);
		r.event(t + 4, Kind.CHUNK_FOREGROUND, 0, 4);
		check(find(r.snapshots().getLast(), Kind.FIRST_CHUNK, cancelled, 4) < 0, "unrelated reconnect must not match");
	}

	private static void closeTail() {
		Recorder r = new Recorder();
		long t = 3 * SECOND;
		r.start(0);
		r.frame(t - 1, 5);
		int closed = r.begin(t, Kind.BACKGROUND_CLOSE, -4);
		r.event(t + 1, Kind.BACKGROUND_CLEANUP, 0, -4);
		for (int i = 1; i <= 59000; i++) {
			long now = t + i * 1_000_000L;
			r.add(now, Kind.GAME_RENDER, 900_000, 0);
			r.frame(now, 5);
		}
		check(r.activeAt(t + 59 * SECOND), "60-second tail not cut to switch length");
		r.add(t + 59 * SECOND + 1, Kind.QUIET_RELOAD_WAIT, 150_000_000L, 0);
		r.add(t + 59 * SECOND + 2, Kind.HUD_STATE, 0, 6);
		r.frame(t + 59 * SECOND + 300_000_000L, 5);
		r.add(t + SwitchDiagnostics.CLOSE_TAIL + 1, Kind.HUD_STATE, 0, 7);
		r.frame(t + SwitchDiagnostics.CLOSE_TAIL + 2, 5);
		var trace = r.snapshots().getFirst();
		check(trace.compact() && !trace.overflow() && trace.reading().complete(), "compact ring survives 1000 FPS");
		check(trace.data().time.length <= Recorder.COMPACT_SIZE
			&& trace.data().time[trace.data().time.length - 1] <= t + SwitchDiagnostics.CLOSE_TAIL, "hard close cap");
		check(r.snapshots().size() == 2 && r.snapshots().getLast().trigger() == Kind.AUTO_STALL,
			"the second gap ends after the hard cap and has a separate window");
		check(find(trace, Kind.BACKGROUND_CLOSE, closed, -4) >= 0 && find(trace, Kind.BACKGROUND_CLEANUP, closed, -4) >= 0,
			"close and cleanup retained after full ring wraps");
		check(find(trace, Kind.QUIET_RELOAD_WAIT, 0, 0) >= 0 && find(trace, Kind.LONG_FRAME, 0, 5) >= 0, "late stall retained");
		check(find(trace, Kind.HUD_STATE, 6, 0) >= 0 && find(trace, Kind.HUD_STATE, 7, 0) < 0, "late records clipped");
		check(trace.reading().peakNs() == 300_000_000L, "exact spike independent of compact summary");

		r = new Recorder();
		r.start(0);
		r.begin(t, Kind.BACKGROUND_CLOSE, -1);
		for (int i = 1; i <= 10; i++) {
			int id = r.begin(t + i);
			r.end(id, t + i);
		}
		check(r.snapshots().size() == 8 && r.snapshots().getFirst().trigger() == Kind.BACKGROUND_CLOSE,
			"burst of swaps preserves close observation");
		for (int i = 0; i < Recorder.SIZE + 1; i++) r.add(t + 20 + i, Kind.PACK_STATE, 0, 1);
		check(r.snapshots().getFirst().overflow(), "compact overflow visible");
		r.stop();
		check(!r.snapshots().getFirst().reading().complete(), "manual stop preserves partial close");
	}

	private static void streamSamples() {
		Recorder r = new Recorder();
		long t = 3 * SECOND;
		r.start(0);
		r.begin(t, Kind.MANUAL, 0);
		r.session(t + 1, -3, 5, 10, 100, 25, 500, 1000);
		r.session(t + 2, 1, 1, 8, 200, 3, 10, 10);
		r.session(t + 3, 3, 9, 12, 333, 0, 550, 1200);
		r.session(t + 4, -1, 0, 0, 0, 0, 5, -1);
		r.frame(t + 2 * SECOND);
		var trace = r.snapshots().getFirst();
		check(trace.reading().complete() && find(trace, Kind.RECEIVED_BYTES, -1, -3) >= 0, "first sample is unknown");
		check(find(trace, Kind.RECEIVED_BYTES, 50, 3) >= 0 && find(trace, Kind.SENT_BYTES, 200, 3) >= 0,
			"TCP deltas follow session through role changes");
		check(find(trace, Kind.RECEIVED_BYTES, -1, -1) >= 0 && find(trace, Kind.CHUNK_QUEUE, 25, -3) >= 0,
			"counter reset and queue sample");
	}

	private static void bounds() {
		Recorder r = new Recorder();
		r.start(0);
		for (int i = 1; i <= 11; i++) {
			int id = r.begin(3 * SECOND + i);
			r.end(id, 3 * SECOND + i + 1);
		}
		check(r.snapshots().size() == 8 && r.snapshots().getFirst().id() == 4, "latest eight switches");
		for (int i = 0; i < Recorder.SIZE + 100; i++) r.add(4 * SECOND + i, Kind.GAME_RENDER, 100, 0);
		r.frame(6 * SECOND);
		var last = r.snapshots().getLast();
		check(last.overflow() && !last.reading().complete(), "overflow must be explicit");
		check(last.data().time.length == Recorder.SIZE, "hard ring bound");
		for (int i = 1; i < last.data().time.length; i++) {
			check(last.data().time[i] >= last.data().time[i - 1], "chronology after wraparound");
		}
	}

	/** Stable 50fps synthetic play, independent of real scheduler speed. */
	private static long play(Recorder r, long t, int frames) {
		for (int i = 0; i < frames; i++) r.frame(t += SECOND / 50, 1);
		return t;
	}

	private static void focusedAndIdle() {
		int normal = 1 | 2 | 128;
		check(SwitchDiagnostics.focusedPlay(normal) && SwitchDiagnostics.focusedPlay(normal | 4), "mouse optional");
		for (int bit : new int[]{1, 2, 8, 16, 32, 64, 128}) {
			check(!SwitchDiagnostics.focusedPlay(normal ^ bit), "non-playing condition " + bit);
		}
		Recorder r = new Recorder();
		r.start(0);
		r.frame(0, 1, true);
		r.frame(SECOND, 1, false);
		r.frame(2 * SECOND, 1, false);
		check(!r.canSample(2 * SECOND + SECOND / 2), "no sampling while idle");
		r.frame(3 * SECOND, 1, true);
		for (int i = 1; i <= 200; i++) r.frame(3 * SECOND + i * SECOND / 10, 1);
		check(r.snapshots().isEmpty(), "focus transitions and steady 10fps must not fill the recorder");
		r.stop();
	}

	private static void automatic() {
		Recorder r = new Recorder();
		r.start(0);
		r.frame(0, 1);
		long t = play(r, 0, 150);
		check(r.canSample(t + SECOND / 2) && !r.canSample(t + 2 * SECOND + 1), "bounded pre-trigger sampling");
		r.add(t + 350_000_000L, Kind.STALL_SAMPLE, 350_000_000L, 1);
		r.add(t + 350_000_000L, Kind.STALL_CONTEXT, 350_000_000L, 36);
		r.add(t + 470_000_000L, Kind.SLOW_TICK, 460_000_000L, 0);
		r.frame(t += 475_000_000L, 1);
		var first = r.snapshots().getFirst();
		check(first.trigger() == Kind.AUTO_STALL && !first.reading().complete(), "first automatic trace without any switch");
		check(first.data().time[0] == SECOND && first.reading().baselineNs() == 20_000_000L
			&& first.reading().peakNs() == 475_000_000L, "two seconds before the gap, not before its return");
		check(find(first, Kind.STALL_CONTEXT, 36, 0) >= 0 && find(first, Kind.SLOW_TICK, 0, 0) >= 0,
			"preserve evidence collected before the trigger");
		t = play(r, t, 70);
		r.frame(t += 130_000_000L, 1);
		t = play(r, t, 99);
		check(r.snapshots().size() == 1 && !r.snapshots().getFirst().reading().complete(), "cluster shares a longer tail");
		t = play(r, t, 1);
		check(r.snapshots().getFirst().reading().complete(), "full tail recorded after last spike");
		t = play(r, t, 4000);
		r.frame(t += 434_000_000L, 1);
		t = play(r, t, 150);
		r.frame(t += 120_000_000L, 1);
		t = play(r, t, 150);
		check(r.snapshots().size() == 3 && r.snapshots().getLast().reading().peakNs() == 120_000_000L, "relative frame spike");
		int manual = r.begin(t, Kind.MANUAL, 0);
		t = play(r, t, 150);
		int close = r.begin(t, Kind.BACKGROUND_CLOSE, -2);
		r.event(t + 1, Kind.BACKGROUND_CLEANUP, 0, -2);
		for (int i = 0; i < 40; i++) {
			int id = r.begin(t += 1000, Kind.SWITCH_BEGIN, -3);
			r.end(id, t + 1);
		}
		var retained = r.snapshots();
		check(retained.size() == 8 && retained.get(0).reading().peakNs() == 475_000_000L
			&& retained.get(1).reading().peakNs() == 434_000_000L, "strongest distinct gaps survive a switch burst");
		check(retained.get(2).id() == manual && retained.get(3).id() == close, "manual and close survive");
		r.stop();
		check(!r.snapshots().getLast().reading().complete(), "early stop freezes partial, never invents a tail");
		Recorder dense = new Recorder();
		dense.start(0);
		t = play(dense, 0, 150);
		for (int i = 0; i < 61; i++) dense.frame(t += SECOND / 2, 1);
		check(dense.snapshots().size() == 1 && dense.snapshots().getFirst().timeout(), "cluster cannot extend forever");
	}

	private static void network() {
		Recorder r = new Recorder();
		r.start(SECOND);
		long t = play(r, SECOND, 180);
		r.pong(t, -7, 13, t - 300_000_000L, t, 0, 10_000_000L);
		check(r.snapshots().isEmpty(), "never compare with a pre-opt-in RTT");
		r.pong(t, -7, 14, t - 100_000_000L, t, t - SECOND, -1);
		r.pong(t, -7, 15, t - 300_000_000L, t, t - SECOND, 20_000_000L);
		r.pingState(t, 7, true, t - 300_000_000L, t, 6 * SECOND);
		r.pingState(t, -8, true, 0, 2 * SECOND, 6 * SECOND);
		r.pingState(t, -9, false, t - SECOND, t, 6 * SECOND);
		t = play(r, t, 100);
		var net = r.snapshots().getFirst();
		check(net.trigger() == Kind.AUTO_RTT && net.reading().complete() && net.reading().peakNs() == 20_000_000L,
			"a network-only spike must not imply a slow client frame");
		int result = find(net, Kind.PING_RTT, 15, -7);
		int delta = find(net, Kind.PING_ABS_DELTA, 15, -7);
		check(result >= 0 && net.data().duration[result] == 300_000_000L && delta >= 0
			&& net.data().duration[delta] == 280_000_000L, "raw RTT and adjacent change, role at send");
		check(find(net, Kind.PING_ABS_DELTA, 13, -7) < 0 && find(net, Kind.PING_ABS_DELTA, 14, -7) < 0,
			"missing or unrecorded previous sample");
		check(find(net, Kind.PING_STATUS, 1, 7) >= 0 && find(net, Kind.PING_STATUS, 0, -8) >= 0
			&& find(net, Kind.PING_STATUS, 3, -9) >= 0, "fresh / no measurement / no connection");
		t = play(r, t, 200);
		r.begin(t, Kind.MANUAL, 0);
		r.pingState(t, 7, true, t - 7 * SECOND, t - 6 * SECOND, 6 * SECOND);
		r.pong(t, 7, 16, SECOND - 1, t, SECOND - 2, 200);
		var tail = r.snapshots().getLast();
		int stale = find(tail, Kind.PING_STATUS, 2, 7);
		check(stale >= 0 && tail.data().duration[stale] == 6 * SECOND && find(tail, Kind.PING_RTT, 16, 7) < 0,
			"unanswered is stale, not zero RTT, no echo from before enabled");
		for (int i = 0; i < 12; i++) r.begin(t + i, Kind.SWITCH_BEGIN, -2);
		check(r.snapshots().getFirst().trigger() == Kind.AUTO_RTT, "retain representative network-only event");
	}

	private static void stackSignals() {
		var lock = new StackTraceElement("java.util.concurrent.locks.ReentrantLock", "lock", "private", 0);
		var clear = new StackTraceElement("journeymap.client.model.region.ImageHolder", "clear", "unexported", 0);
		var reset = new StackTraceElement("journeymap.client.JourneymapClient", "reset", null, 0);
		var theme = new StackTraceElement("journeymap.client.io.ThemeLoader", "loadThemeFromFile", null, 0);
		var file = new StackTraceElement("sun.nio.ch.FileDispatcherImpl", "read", null, 0);
		check(SwitchDiagnostics.context(new StackTraceElement[]{lock, clear, reset}, Thread.State.WAITING) == (4 | 32 | 128),
			"map image lock and map reset");
		check(SwitchDiagnostics.context(new StackTraceElement[]{clear}, Thread.State.RUNNABLE) == 16, "clear need not wait");
		check(SwitchDiagnostics.context(new StackTraceElement[]{file, theme}, Thread.State.RUNNABLE) == (16 | 1 | 64),
			"file API and theme on same stack");
	}

	private static void crowdedTail() {
		Recorder r = new Recorder();
		r.start(0);
		long t = 3 * SECOND;
		r.frame(0, 1);
		for (int i = 1; i <= 63_000; i++) {
			long now = i * 1_000_000L;
			if (now == t) {
				r.begin(now, Kind.BACKGROUND_CLOSE, -17);
				r.event(now, Kind.BACKGROUND_CLEANUP, 0, -17);
			}
			if (i % 500 == 0) {
				for (int s = 1; s <= 16; s++) {
					int owner = s == 1 ? s : -s;
					r.session(now, owner, 9, 20, 2000, 4, i, 3L * i);
					r.pingState(now, owner, true, now - 25_000_000L, now, 6 * SECOND);
					if (i % 2000 == 0) {
						r.add(now, Kind.PING_SENT, 0, i / 2000, owner);
						r.pong(now, owner, i / 2000, now - 25_000_000L, now, now - SECOND, 27_000_000L);
					}
				}
				for (int j = 0; j < 6; j++) r.add(now, Kind.HUD_CALLS, 0, i);
			}
			if (i % 100 == 0) {
				r.add(now, Kind.INPUT_STATE, 0, 135, 1);
				r.add(now, Kind.SODIUM_VISIBLE, 0, 732, 1);
				r.add(now, Kind.CENTER_AVAILABLE, 0, 1, 1);
				r.add(now, Kind.GC_SAMPLE, 0, 0);
			}
			r.add(now, Kind.GAME_RENDER, 700_000, 0);
			r.frame(now, 1);
		}
		var trace = r.snapshots().getFirst();
		check(trace.compact() && trace.reading().complete() && !trace.overflow(), "16-session tail, 1000fps, no lost milestones");
		check(find(trace, Kind.PING_RTT, 31, -16) >= 0 && find(trace, Kind.SODIUM_VISIBLE, 732, 1) >= 0,
			"compact trace retains renderer and last session's RTT");
	}

	private static void export() throws Exception {
		Path temp = Files.createTempDirectory("twinly-trace-test-");
		Path first = null, second = null;
		try {
			try {
				SwitchDiagnostics.export(temp);
				throw new AssertionError("empty export");
			} catch (IOException expected) {
				check(!Files.exists(temp.resolve("logs")), "empty exports must not create files");
			}
			SwitchDiagnostics.setEnabled(true);
			SwitchDiagnostics.frame();
			int id = SwitchDiagnostics.beginSwitch();
			SwitchDiagnostics.mark(Kind.CHUNK_PRIORITY, 42);
			SwitchDiagnostics.mark(Kind.SWITCH_CONTEXT, 12);
			SwitchDiagnostics.trigger(Kind.CONFIGURATION_BEGIN, -3);
			SwitchDiagnostics.mark(Kind.WORLD_LOGIN, 0, -3);
			SwitchDiagnostics.mark(Kind.CHUNK_DEFERRED, 11, -3);
			SwitchDiagnostics.finishSlowTimer(Kind.SLOW_PACKETS, 0);
			SwitchDiagnostics.finishTimer(Kind.GAME_RENDER, SwitchDiagnostics.startTimer());
			SwitchDiagnostics.endSwitch(id);
			SwitchDiagnostics.frame();
			check(SwitchDiagnostics.latest().pending(), "post-window");
			SwitchDiagnostics.setEnabled(false);
			check(!SwitchDiagnostics.latest().pending() && !SwitchDiagnostics.latest().complete(), "early stop");
			check(!Files.exists(temp.resolve("logs")), "no automatic output");
			first = SwitchDiagnostics.export(temp);
			var inProgress = SwitchDiagnostics.exportAsync(temp);
			SwitchDiagnostics.clear();
			second = inProgress.join();
			check(SwitchDiagnostics.captureCount() == 0 && !first.equals(second), "clear and unique filenames");
			check(first.getParent().equals(temp.resolve("logs").resolve("twinly")), "local destination");
			String csv = Files.readString(first);
			check(csv.equals(Files.readString(second)), "export uses click-time snapshot");
			check(csv.contains("trace v2") && csv.contains("switch_id,offset_ns,kind,duration_ns,value,session,role")
				&& csv.contains("trigger=CONFIGURATION_BEGIN") && csv.contains("origin_ns=0") && csv.contains(",11,3,BACKGROUND"),
				"v2 keeps original columns first and correlates local ordinals");
			check(csv.contains("complete=false") && csv.contains(",CHUNK_PRIORITY,0,42") && csv.contains(",FRAME,"), "partial CSV data");
			check(csv.contains(",SWITCH_BEGIN,") && csv.contains(",SWITCH_END,") && csv.contains(",GAME_RENDER,"), "timing data");
			for (String row : csv.lines().toList()) {
				if (row.startsWith("#") || row.startsWith("switch_id,")) continue;
				check(row.matches("[0-9]+,-?[0-9]+,[A-Z_]+,[0-9]+,-?[0-9]+,[0-9]+,(CLIENT|FOREGROUND|BACKGROUND)"), "only numeric data and enum labels");
			}
			check(csv.contains(",SWITCH_CONTEXT,0,12") && !csv.contains(",SLOW_PACKETS,"), "context and disabled timer");
			check(!csv.contains(temp.toString()) && !csv.contains("Secret.java"), "no local path in export");
		} finally {
			SwitchDiagnostics.setEnabled(false);
			SwitchDiagnostics.clear();
			if (first != null) Files.deleteIfExists(first);
			if (second != null) Files.deleteIfExists(second);
			Files.deleteIfExists(temp.resolve("logs").resolve("twinly"));
			Files.deleteIfExists(temp.resolve("logs"));
			Files.deleteIfExists(temp);
		}
	}
}
