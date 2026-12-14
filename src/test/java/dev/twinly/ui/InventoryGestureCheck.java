package dev.twinly.ui;

/** No Minecraft bootstrap or companion mod is required to test wheel settings and slot bounds. */
public final class InventoryGestureCheck {
	private InventoryGestureCheck() {}

	private static void require(boolean ok) {
		if (!ok) throw new AssertionError();
	}

	public static void main(String[] args) {
		var steps = new InventoryGestureSettings.Steps();
		require(steps.take(0.6, false) == 0);
		require(steps.take(0.5, false) == 1);
		require(steps.take(-0.8, false) == 0);
		require(steps.take(-0.3, false) == -1);
		require(steps.take(-3.1, true) == -1);
		require(steps.take(0.03, true) == 1);
		require(steps.take(Double.NaN, false) == 0);
		require(steps.take(Double.POSITIVE_INFINITY, false) == 0);
		require(steps.take(-111, false) == -8);
		require(steps.take(0.1, false) == 0);
		for (boolean inverse : new boolean[]{false, true}) {
			for (boolean aware : new boolean[]{false, true}) {
				var mode = new InventoryGestureSettings.Wheel(inverse, aware, true, false);
				require(mode.push(-1, false) != inverse);
				require(mode.push(+1, false) == inverse);
				require(mode.push(+1, true) == (inverse != aware));
			}
		}
		for (int i = -1; i <= 46; i++) {
			require(SessionTransfers.inGrid(i) == (i > 0 && i <= 4));
			require(SessionTransfers.supported(i) == ((i >= 1 && i <= 4) || (i >= 9 && i <= 44)));
		}
		System.out.println("TWINLY_WHEEL_SETTINGS_PASS normal/inverted/position, fractional/notch, bounded, safe slot ranges");
	}
}
