package dev.twinly;

/** Physical pixels per layout unit, bounded independently for each part of the interface. */
public record UiScale(float min, float max) {
	public static final int MIN = 1, MAX = 100, OVERLAY_MAX = 200;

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

	/** Stay compact in gameplay instead of treating an overlay like a full-screen menu. */
	public static UiScale accounts(int w, int h, int width, int height, int guiScale) {
		// Include both six-unit margins in the hard fit limit, not the target panel width.
		UiScale fit = fit(w, h, width + 12, height + 12, guiScale);
		// About 216..504 pixels at 1080p for one column. Don't shrink a wide row of
		// cards to that same width at the expense of readable names and metrics.
		float small = Math.clamp(216f / width, 1f, 1.44f);
		float large = Math.clamp(504f / width, 1.5f, 3.6f);
		return fit.compact(w, h, small, large);
	}

	public static UiScale notifications(int w, int h, int guiScale) {
		// Four two-line toasts and the switch banner, including margins.
		// A single 196-unit card occupies 196..490 physical pixels at 1080p.
		return fit(w, h, 220, 230, guiScale).compact(w, h, 1f, 2.5f);
	}

	private UiScale compact(int w, int h, float small, float large) {
		// Respect the shorter axis on ultrawide/portrait windows. Keep a usable
		// range in a tiny window and never exceed the actual space available.
		float density = Math.min(w / 1920f, h / 1080f);
		float end = Math.min(max, Math.max(1.5f, large * density));
		float start = Math.min(min, Math.max(1f, small * density));
		return new UiScale(Math.min(start, end * 0.8f), end);
	}

	public static int clamp(int percent) {
		return Math.clamp(percent, MIN, MAX);
	}

	public static int clampOverlay(int percent) {
		return Math.clamp(percent, MIN, OVERLAY_MAX);
	}

	/** Keep the old 1–100 settings unchanged; above that grow, but still fit. */
	public float overlayPixels(int percent, UiScale hardFit) {
		if (percent <= MAX) return pixels(percent);
		return Math.max(max, Math.min(hardFit.max, max * clampOverlay(percent) / MAX));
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
