package dev.twinly.session;

/** Client-thread-only. Throttle only replay; always make progress even under repeated swaps. */
final class ChatRestoreBudget {
	private int gentleTicks;

	void onSwitch() { gentleTicks = 10; }
	boolean tick() {
		if (gentleTicks == 0) return false;
		gentleTicks--;
		return true;
	}

	static int rowLimit(boolean gentle) { return gentle ? 8 : 64; }
	static long nanosLimit(boolean gentle) { return gentle ? 200_000L : 850_000L; }
}
