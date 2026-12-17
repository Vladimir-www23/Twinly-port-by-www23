package dev.twinly.diagnostics;

import dev.twinly.diagnostics.SwitchDiagnostics.Data;
import dev.twinly.diagnostics.SwitchDiagnostics.Kind;
import dev.twinly.diagnostics.SwitchDiagnostics.Trace;

/** One bounded summary per retained window. No data-dependent strings, file reads, or per-row objects. */
record TraceTimeline(int replies, String line) {
	static TraceTimeline of(Trace trace) {
		Data data = trace.data();
		int trigger = -1, context = -1, returned = -1, frame = -1, phase = -1, rtt = -1, replies = 0;
		boolean wantContext = false;
		for (int i = 0; i < data.time.length; i++) {
			Kind kind = data.kind[i];
			if (kind == Kind.PING_RTT) replies++;
			if (data.time[i] < trace.start()) continue;
			// SWITCH_CONTEXT carries no id. Do not borrow a later switch's context.
			if (kind == Kind.SWITCH_BEGIN || kind == Kind.SWITCH_END) wantContext = false;
			if (kind == trace.trigger() && data.value[i] == trace.id()) {
				trigger = i;
				wantContext = kind == Kind.SWITCH_BEGIN;
			} else if (kind == Kind.SWITCH_CONTEXT && wantContext) {
				context = i;
				wantContext = false;
			} else if (kind == Kind.SWITCH_END && data.value[i] == trace.id()) {
				returned = i;
			} else if ((kind == Kind.FRAME || kind == Kind.LONG_FRAME) && data.duration[i] >= 100_000_000L
					&& prefer(data, frame, i)) {
				frame = i;
				phase = -1;
			} else if (frame >= 0 && data.time[i] == data.time[frame] && kind.name().startsWith("PHASE_")
					&& (phase < 0 || data.duration[i] > data.duration[phase])) {
				phase = i;
			} else if (kind == Kind.PING_RTT && data.duration[i] >= 250_000_000L
					&& (rtt < 0 || data.duration[i] > data.duration[rtt])) rtt = i;
		}

		StringBuilder line = new StringBuilder("# [").append(trace.id()).append("] ")
			.append(trace.clock().event(trace.start())).append(" ").append(trace.trigger());
		if (trigger >= 0) owner(line, data.owner[trigger]);
		if (context >= 0) describeSwitch(line, data.owner[context], data.value[context]);
		// Rows are in recorder order; ties within a frame keep that order.
		int[] highlights = {returned, frame, rtt};
		java.util.Arrays.sort(highlights);
		for (int i : highlights) {
			if (i < 0) continue;
			line.append(" -> +").append(ms(data.time[i] - trace.start())).append("ms ")
				.append(data.kind[i]).append(' ').append(ms(data.duration[i])).append("ms");
			owner(line, data.owner[i]);
			if (i == frame) {
				if (data.value[i] != 0) line.append(" [not continuous play]");
				detail(line, data, slowCall(data, frame));
				detail(line, data, phase);
			}
		}
		if (!trace.reading().complete()) line.append(" [partial]");
		return new TraceTimeline(replies, line.toString());
	}

	// The triggering tick often ends *before* AUTO_STALL. Include a slow call only
	// when its entire measured interval belongs to this frame (never add nested times).
	private static int slowCall(Data data, int frame) {
		long start = data.time[frame] - data.duration[frame];
		int slow = -1;
		for (int i = frame - 1; i >= 0 && data.time[i] >= start; i--) {
			if (data.duration[i] < 50_000_000L || data.time[i] - data.duration[i] < start) continue;
			if (data.kind[i].name().startsWith("SLOW_") && (slow < 0 || data.duration[i] > data.duration[slow])) slow = i;
		}
		return slow;
	}

	private static void detail(StringBuilder line, Data data, int i) {
		if (i < 0) return;
		line.append(" [").append(data.kind[i]).append(' ');
		if (data.duration[i] < 1_000_000L) line.append("<1");
		else line.append(ms(data.duration[i]));
		line.append("ms]");
	}

	// Opening a menu or switching focus after a stall must not hide the gameplay stall.
	private static boolean prefer(Data data, int old, int next) {
		if (old < 0) return true;
		boolean playing = data.value[next] == 0, previousPlaying = data.value[old] == 0;
		if (playing != previousPlaying) return playing;
		return data.duration[next] > data.duration[old];
	}

	private static void describeSwitch(StringBuilder line, int from, int flags) {
		if ((flags & 1) != 0) line.append(" [from menu]");
		else if (from != 0) {
			line.append(" [from");
			owner(line, from);
			line.append(']');
		}
		if ((flags & 2) != 0) line.append(" [from host]");
		if ((flags & 4) != 0) line.append(" [to host]");
		if ((flags & 8) != 0) line.append(" [different dimension]");
		if ((flags & 16) != 0) line.append(" [different endpoint]");
		if ((flags & 32) != 0) line.append(" [reconfiguring]");
	}

	private static void owner(StringBuilder line, int owner) {
		if (owner != 0) line.append(owner > 0 ? " FG" : " BG").append(Math.abs(owner));
	}

	private static long ms(long ns) { return Math.round(ns / 1_000_000.0); }
}
