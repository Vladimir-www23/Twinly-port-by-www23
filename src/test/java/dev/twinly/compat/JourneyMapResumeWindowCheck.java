package dev.twinly.compat;

/** Deterministic monotonic-clock checks of the exact gate used by JourneyMap's native start hook. */
public final class JourneyMapResumeWindowCheck {
	public static void main(String[] args) {
		var w = new JourneyMapResumeWindow();
		Object level = new String("overworld"), other = new String("overworld");
		check(!w.hold(7, level, 12, 0));
		w.arm(7, level, 10);
		w.closed(8);
		check(w.owns(7, level));
		check(!w.owns(7, other));
		check(!w.owns(8, level));
		check(w.hold(7, level, 12, 10));
		check(w.hold(7, level, 1, 10 + JourneyMapResumeWindow.MAX_NANOS - 1));
		check(!w.hold(7, level, 1, 10 + JourneyMapResumeWindow.MAX_NANOS));
		check(!w.armed());
		check(!w.owns(7, level));
		w.arm(7, level, 10);
		check(!w.hold(7, level, 0, 11)); // earlier if chunks finished
		w.arm(7, level, 10);
		check(!w.hold(7, other, 12, 11)); // dimension equality alone is unsafe
		w.arm(7, level, 10);
		check(!w.hold(8, level, 12, 11));
		w.arm(7, level, 10);
		check(!w.hold(7, null, 12, 11));
		w.arm(7, level, 10);
		w.closed(7);
		check(!w.hold(7, level, 12, 11));
		w.arm(7, level, 10);
		w.clear(); // disable or return to menu
		check(!w.armed());
		w.arm(7, level, Long.MAX_VALUE - 1);
		check(w.hold(7, level, 12, Long.MIN_VALUE + 1));
	}
	private static void check(boolean value) { if (!value) throw new AssertionError(); }
}
