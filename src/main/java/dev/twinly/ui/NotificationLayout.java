package dev.twinly.ui;

import dev.twinly.TwinlyConfig;

/** Position in toast units; the editor and the overlays use this exact geometry. */
record NotificationLayout(int x, int y, int width, int height) {
	static final int WIDTH = 196, EDGE = 8, GAP = 5;
	static final int STACK_HEIGHT = 4 * 40 + 3 * GAP + 2 * EDGE;

	private static int at(float fraction, int screen, int span) {
		return EDGE + Math.round(fraction * Math.max(0, screen - span - 2 * EDGE));
	}

	private static float fraction(float pos, int screen, int span) {
		return Math.clamp((pos - EDGE) / Math.max(1, screen - span - 2 * EDGE), 0f, 1f);
	}

	private static int left(TwinlyConfig c, int sw) {
		return at(c.notificationX, sw, WIDTH);
	}

	/** The switch notice has its own anchor and a variable width, even for a single style. */
	static NotificationLayout banner(TwinlyConfig c, int sw, int sh, int w, int h, float units) {
		int x = at(c.bannerX, sw, w);
		int bottom = OverlaySpace.bottom(sw, sh, x, w, units);
		return new NotificationLayout(x, at(c.bannerY, bottom, h), w, h);
	}

	void placeBanner(TwinlyConfig c, int sw, int sh, float left, float top, float units) {
		c.bannerX = fraction(left, sw, width);
		int bottom = OverlaySpace.bottom(sw, sh, at(c.bannerX, sw, width), width, units);
		c.bannerY = fraction(top, bottom, height);
	}

	static int bottom(TwinlyConfig c, int sw, int sh, float units) {
		return OverlaySpace.bottom(sw, sh, left(c, sw), WIDTH, units);
	}

	static NotificationLayout at(TwinlyConfig c, int sw, int sh, int height) {
		int x = left(c, sw);
		int y = at(c.notificationY, sh, height);
		return new NotificationLayout(x, y, WIDTH, height);
	}

	static void place(TwinlyConfig c, int sw, int sh, float x, float y, int h) {
		place(c, sw, sh, x, y, h, 0);
	}

	static void place(TwinlyConfig c, int sw, int sh, float x, float y, int h, float units) {
		c.notificationX = fraction(x, sw, WIDTH);
		sh = bottom(c, sw, sh, units);
		c.notificationY = fraction(y, sh, h);
	}

	/** Newest stays at the chosen anchor. Only shift a stack if it would exceed the viewport. */
	int firstY(boolean downward, int totalHeight, int screenH) {
		return downward ? Math.min(y, screenH - EDGE - totalHeight) : Math.max(y, EDGE + totalHeight - height);
	}

	/** Keep a fresh mention toast from obscuring its own button. Do not change the saved anchor. */
	NotificationLayout avoidButton(boolean down, int total, int screenH, int left, int top, int right, int bottom) {
		int start = firstY(down, total, screenH) - (down ? 0 : total - height);
		if (x + width <= left || x >= right || start + total <= top || start >= bottom) return this;
		if (top >= EDGE + total + GAP)
			return new NotificationLayout(x, top - GAP - (down ? total : height), width, height);
		if (left >= EDGE + width + GAP)
			return new NotificationLayout(left - GAP - width, y, width, height);
		return this;
	}

	boolean contains(double px, double py) {
		return px >= x && px < x + width && py >= y && py < y + height;
	}
}
