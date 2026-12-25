package dev.twinly.session;

import dev.twinly.TwinlyConfig;
import dev.twinly.session.HandoverGate.Result;

/** Pure simulated clock (no sleeps, render loop, world, I/O or sockets). */
final class HandoverGateCheck {
	private static long ms(long n) { return n * 1_000_000L; }

	private static void check(boolean ok, String message) {
		if (!ok) throw new AssertionError(message);
	}

	static void run() {
		var config = TwinlyConfig.get();
		boolean old = config.experimentalSwapHandover;
		try {
			config.experimentalSwapHandover = false;
			check(!SwapHandover.begin(null, null), "experiment off must bypass every game-state change");
		} finally {
			config.experimentalSwapHandover = old;
		}

		long start = ms(1000);
		var normal = new HandoverGate(start);
		for (int i = 0; i < 6; i++) check(normal.frame(start + ms(30 * i), true, true) == Result.WAIT, "minimum visibility");
		check(normal.frame(start + ms(180), true, true) == Result.READY, "3 stable frame intervals");
		check(normal.frame(start + ms(1200), false, false) == Result.READY, "a finished gate can't produce another outcome");

		var stall = new HandoverGate(start);
		for (int i = 0; i < 6; i++) stall.frame(start + ms(30 * i), true, true);
		check(stall.frame(start + ms(480), true, true) == Result.WAIT, "stall resets smooth sequence");
		check(stall.frame(start + ms(510), true, true) == Result.WAIT, "only one smooth frame");
		check(stall.frame(start + ms(540), true, true) == Result.WAIT, "only two smooth intervals");
		check(stall.frame(start + ms(570), true, true) == Result.READY, "settled after initial stall");

		var missing = new HandoverGate(start);
		for (int i = 1; i < 30; i++) check(missing.frame(start + ms(30 * i), true, false) == Result.WAIT, "no terrain");
		check(missing.frame(start + ms(900), true, false) == Result.TIMEOUT, "missing map/meshes cannot freeze forever");
		var thaw = new HandoverGate(start);
		check(thaw.frame(start + ms(1500), true, false) == Result.TIMEOUT, "timeout on first resumed frame");

		var interrupted = new HandoverGate(start);
		check(interrupted.frame(start + ms(10), false, true) == Result.INTERRUPTED, "stale world/configuration or screen change");
		check(interrupted.frame(start + ms(500), true, true) == Result.INTERRUPTED, "late callback cannot restore a different world");

		var reset = new HandoverGate(start);
		for (int i = 1; i < 6; i++) reset.frame(start + ms(30 * i), true, true);
		check(reset.frame(start + ms(180), true, false) == Result.WAIT, "readiness regressed at activation");
		for (int i = 7; i <= 9; i++) check(reset.frame(start + ms(30 * i), true, true) == Result.WAIT, "need new ready sequence");
		check(reset.frame(start + ms(300), true, true) == Result.READY, "terrain recovered");
		var slower = new HandoverGate(start);
		for (int i = 1; i < 9; i++) check(slower.frame(start + ms(100 * i), true, true) == Result.WAIT, "slow frames don't count");
		check(slower.frame(start + ms(900), true, true) == Result.TIMEOUT, "slow renderer also bounded");

		System.out.println("Handover: disabled path, minimum visibility, stable frames, regression, stall, timeout and invalidation OK");
	}
}
