package dev.twinly;

/** Physical pixels per layout unit, bounded independently for each part of the interface. */
public record UiScale(float min, float max) {
	public static final int MIN = 1, MAX = 100;

	/** The same limits are used for drawing, restoring old settings and pointer hit testing. */
	public static UiScale fit(int windowWidth, int windowHeight, int width, int height, int guiScale) {
		int w = Math.max(1, windowWidth), h = Math.max(1, windowHeight);
		float full = Math.min(w / (float) width, h / (float) height);
		// uiWidth/uiHeight truncate. A rounding error at the endpoint must not cut off a row.
		if ((int) (w / full) < width || (int) (h / full) < height) full = Math.nextDown(full);
		// Keep text near its native size even at the bottom. For a tiny window use the
		// largest readable lower bound that still leaves room to adjust the slider.
		float readable = Math.min(guiScale, Math.max(1.5f, guiScale * 0.5f));
		return new UiScale(Math.min(readable, full * 0.8f), full);
	}

	public static int clamp(int percent) {
		return Math.clamp(percent, MIN, MAX);
	}

	public float pixels(int percent) {
		if (percent <= MIN) return min;
		if (percent >= MAX) return max;
		return min + (max - min) * (percent - MIN) / (MAX - MIN);
	}

	public int percent(float pixels) {
		float t = Math.clamp((pixels - min) / (max - min), 0, 1);
		return MIN + Math.round(t * (MAX - MIN));
	}

	/** Convert the old relative-to-Minecraft scale, not just its numeric label. */
	int legacyInterface(int saved, int guiScale) {
		return percent(guiScale * Math.clamp(saved, 50, 200) / 100f);
	}

	/** Old HUD values used a piecewise 0..100..400 curve, with 100 at the normal size. */
	int legacyHud(int saved, int guiScale) {
		int p = Math.clamp(saved, 0, 400);
		float small = Math.min(0.2f, max * 0.1f), normal = Math.min(guiScale, max * 0.8f);
		return percent(p <= 100 ? small + (normal - small) * p / 100
			: normal + (max - normal) * (p - 100) / 300);
	}
}
