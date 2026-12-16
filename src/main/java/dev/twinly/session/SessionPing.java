package dev.twinly.session;

import dev.twinly.diagnostics.SwitchDiagnostics;
import dev.twinly.diagnostics.SwitchDiagnostics.Kind;
import java.util.Arrays;

/**
 * One connection's existing ping requests. The echoed millisecond clock is a lookup key only,
 * never an elapsed time or a diagnostic field. Sending and resetting happen on the client
 * thread; vanilla handles the reply on Netty. No references to a listener or world are kept.
 */
final class SessionPing {
	private static final int SLOTS = 16; // > 30 s at the normal two-second interval
	private static final long MAX_RTT = 30_000_000_000L;
	private static final long FRESH = 6_000_000_000L;
	private final long[] keys = new long[SLOTS], sent = new long[SLOTS];
	private final int[] owners = new int[SLOTS], probes = new int[SLOTS];
	private int sequence, lastProbe;
	private long lastSent, lastReply, lastRtt;
	private int smoothed = -1;

	synchronized void sent(long key, long now, int owner) {
		int id = ++sequence;
		int i = id & (SLOTS - 1);
		keys[i] = key;
		sent[i] = now;
		owners[i] = owner;
		probes[i] = id;
		SwitchDiagnostics.mark(Kind.PING_SENT, id, owner);
	}

	synchronized void reply(long key, long now) {
		for (int i = 0; i < SLOTS; i++) {
			if (owners[i] == 0 || keys[i] != key) continue;
			int owner = owners[i];
			owners[i] = 0; // consume once, including on timeout
			long elapsed = now - sent[i];
			if (elapsed < 0 || elapsed > MAX_RTT) return;
			boolean fresh = smoothed >= 0 && now - lastReply < FRESH;
			boolean adjacent = fresh && probes[i] == lastProbe + 1;
			SwitchDiagnostics.matchedPong(owner, probes[i], sent[i], now,
				lastSent, adjacent ? lastRtt : -1);
			// A late valid reply is useful for the trace but must not replace a newer reading.
			if (smoothed >= 0 && sent[i] <= lastSent) return;
			int ms = Math.round(elapsed / 1_000_000f);
			smoothed = fresh ? Math.round(smoothed * 0.6f + ms * 0.4f) : ms;
			lastProbe = probes[i];
			lastSent = sent[i];
			lastReply = now;
			lastRtt = elapsed;
			return;
		}
	}

	synchronized void sample(int owner, boolean available) {
		SwitchDiagnostics.pingState(owner, available, smoothed >= 0 ? lastSent : Long.MIN_VALUE, lastReply, FRESH);
	}

	synchronized int display(long now) {
		return smoothed >= 0 && now - lastReply < FRESH ? smoothed : -1;
	}

	synchronized void reset() {
		Arrays.fill(owners, 0);
		smoothed = -1;
	}
}
