package dev.twinly.ui;

import dev.twinly.TwinlyConfig;

/** Position in toast units; the editor and the overlays use this exact geometry. */
record NotificationLayout(int x, int y, int width, int height) {
	static final int WIDTH = 196, EDGE = 8, GAP = 5;

	static NotificationLayout at(TwinlyConfig c, int sw, int sh, int height) {
		int x = EDGE + Math.round(c.notificationX * Math.max(0, sw - WIDTH - 2 * EDGE));
		int y = EDGE + Math.round(c.notificationY * Math.max(0, sh - height - 2 * EDGE));
		return new NotificationLayout(x, y, WIDTH, height);
	}

	static void place(TwinlyConfig c, int sw, int sh, float x, float y, int h) {
		c.notificationX = Math.clamp((x - EDGE) / Math.max(1, sw - WIDTH - 2 * EDGE), 0f, 1f);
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
