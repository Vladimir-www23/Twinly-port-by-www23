package dev.twinly.session;

/**
 * No sleeps or task draining on the game thread: observe already-completed normal frame
 * intervals. A slow or missing readiness signal never extends the deadline.
 */
final class HandoverGate {
	static final long MIN_WAIT_NS = 180_000_000L;
	static final long MAX_WAIT_NS = 900_000_000L;
	static final long STEADY_FRAME_NS = 65_000_000L;
	static final int REQUIRED_INTERVALS = 3;

	enum Result {
		WAIT(0), READY(1), TIMEOUT(2), INTERRUPTED(3);
		final int code;
		Result(int code) { this.code = code; }
	}

	private final long started;
	private long frameAt;
	private boolean observed;
	private boolean previousReady;
	private int steady;
	private Result result = Result.WAIT;

	HandoverGate(long now) {
		started = now;
	}

	Result frame(long now, boolean ownsTarget, boolean terrainReady) {
		if (result != Result.WAIT) return result;
		if (!ownsTarget) return result = Result.INTERRUPTED;
		if (expired(now)) return result = Result.TIMEOUT;
		steady = observed && previousReady && terrainReady && now - frameAt <= STEADY_FRAME_NS && now - frameAt > 0
			? steady + 1 : 0;
		// Bounded even on very fast rendering and without allocation on each frame.
		steady = Math.min(steady, REQUIRED_INTERVALS);
		frameAt = now;
		observed = true;
		previousReady = terrainReady;
		if (steady >= REQUIRED_INTERVALS && now - started >= MIN_WAIT_NS) return result = Result.READY;
		return Result.WAIT;
	}

	boolean expired(long now) {
		return now - started >= MAX_WAIT_NS;
	}
}
