package dev.twinly.ui;

import dev.twinly.UiScale;

/** Reserve the vanilla hotbar and either offhand slot, without moving panels tucked into the corners.
 * MC GUI units and independently scaled Twinly units are not interchangeable. */
final class OverlaySpace {
	private static final int HALF_WIDTH = 124;
	private static final int HEIGHT = 27;

	private OverlaySpace() {}

	/** At maximum zoom the player must still be able to drag a full stack above the hotbar. */
	static UiScale fit(UiScale range, int windowHeight, int gameScale, int need) {
		int spare = Math.max(1, windowHeight - HEIGHT * gameScale);
		float max = Math.min(range.max(), Math.nextDown(spare / (float) (need + 2)));
		return max == range.max() ? range : new UiScale(Math.min(range.min(), 0.8f * max), max);
	}

	static int bottom(int sw, int sh, int x, int width, float unitsPerGamePixel) {
		float arm = HALF_WIDTH * unitsPerGamePixel + 1;
		boolean overBar = x < sw / 2f + arm && x + width > sw / 2f - arm;
		return overBar ? sh - (int) Math.ceil(HEIGHT * unitsPerGamePixel) : sh;
	}
}
