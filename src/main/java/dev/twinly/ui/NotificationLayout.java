package dev.twinly.ui;

import dev.twinly.TwinlyConfig;

/** Position in toast units; the editor and the overlays use this exact geometry. */
record NotificationLayout(int x, int y, int width, int height) {
	static final int WIDTH = 196, EDGE = 8, GAP = 5;
	static final int STACK_HEIGHT = 4 * 40 + 3 * GAP + 2 * EDGE;

	private static int left(TwinlyConfig c, int sw) {
		return EDGE + Math.round(c.notificationX * Math.max(0, sw - WIDTH - 2 * EDGE));
	}

	static int bottom(TwinlyConfig c, int sw, int sh, float units) {
		return OverlaySpace.bottom(sw, sh, left(c, sw), WIDTH, units);
	}

	static NotificationLayout at(TwinlyConfig c, int sw, int sh, int height) {
		int x = left(c, sw);
		int y = EDGE + Math.round(c.notificationY * Math.max(0, sh - height - 2 * EDGE));
		return new NotificationLayout(x, y, WIDTH, height);
	}

	static void place(TwinlyConfig c, int sw, int sh, float x, float y, int h) {
		place(c, sw, sh, x, y, h, 0);
	}

	static void place(TwinlyConfig c, int sw, int sh, float x, float y, int h, float units) {
		c.notificationX = Math.clamp((x - EDGE) / Math.max(1, sw - WIDTH - 2 * EDGE), 0f, 1f);
		sh = bottom(c, sw, sh, units);
		c.notificationY = Math.clamp((y - EDGE) / Math.max(1, sh - h - 2 * EDGE), 0f, 1f);
	}

	/** Newest stays at the chosen anchor. Only shift a stack if it would exceed the viewport. */
	int firstY(boolean downward, int totalHeight, int screenH) {
		return downward ? Math.min(y, screenH - EDGE - totalHeight) : Math.max(y, EDGE + totalHeight - height);
	}

	boolean contains(double px, double py) {
		return px >= x && px < x + width && py >= y && py < y + height;
	}
}
