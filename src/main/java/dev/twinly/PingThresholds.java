package dev.twinly;

/** Inclusive upper bounds for 5, 4, 3 and 2 bars. Higher pings get one bar. */
public final class PingThresholds {
	public static final int MAX_MS = 99_999;

	private PingThresholds() {}

	public static int[] defaults() {
		return new int[] {50, 100, 160, 260};
	}

	public static boolean valid(int[] limits) {
		if (limits == null || limits.length != 4) return false;
		int previous = -1;
		for (int limit : limits) {
			if (limit <= previous || limit > MAX_MS) return false;
			previous = limit;
		}
		return true;
	}

	/** Passing a valid range is guaranteed by the editor and by config migration. */
	public static int bars(int ms, int[] limits) {
		if (ms < 0) return 0;
		for (int i = 0; i < limits.length; i++) {
			if (ms <= limits[i]) return 5 - i;
		}
		return 1;
	}
}
