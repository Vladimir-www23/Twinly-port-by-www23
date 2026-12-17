package dev.twinly.ui;

import dev.twinly.TwinlyConfig.HudAlignment;

/** Shared geometry for the in-game panel, the editor and the selectable chat rows.
 * Mirror bounding boxes, never the texture or the glyphs inside one. */
record HudRow(float number, float face, float name, float mark, float status, float metrics) {
	static final int SUBTITLE = 10;
	private static final int EDGE = 7, IDENTITY = 21, DOT = 7, SEPARATION = 9;

	static float infoWidth(float status, float extras) {
		return status + extras + (status > 0 && extras > 0 ? 6 : 0);
	}

	/** Width of the longest visible identity plus stable slots; unread state should not resize the panel. */
	static int sideWidth(float name, float subtitle, float status, int extras) {
		float info = infoWidth(status, extras);
		float main = name + (info > 0 ? SEPARATION + info : DOT);
		return (int) Math.ceil(2 * EDGE + IDENTITY + Math.max(main, subtitle));
	}

	private static int markSpace(HudAlignment alignment, boolean mark, float info) {
		// On compact rows the four-unit dot fits inside the nine-unit name/data gap.
		// Do not reserve a second gap or displace the ping when a mention arrives.
		return mark && (!alignment.fitsContent() || info == 0) ? DOT : 0;
	}

	static float nameLimit(HudAlignment alignment, int width, boolean stacked, boolean mark, float info) {
		return width - EDGE * 2 - IDENTITY - markSpace(alignment, mark, info)
			- (stacked || info == 0 ? 0 : info + SEPARATION);
	}

	static HudRow of(HudAlignment alignment, int width, boolean stacked, float nameWidth, boolean mark,
			float statusWidth, float extrasWidth) {
		float info = infoWidth(statusWidth, extrasWidth);
		float identity = IDENTITY + nameWidth + markSpace(alignment, mark, info);
		float content = identity + (stacked || info == 0 ? 0 : SEPARATION + info);
		// Compact side rows stay together; centered rows form two independently centered groups.
		// Justified rows explicitly anchor the controls at the opposite edge, including a short last row.
		float start = alignment == HudAlignment.CENTER ? (width - content) / 2 : EDGE;
		float sx = stacked ? (width - info) / 2 :
			alignment.justified() ? width - EDGE - info : start + content - info;
		float nameX = alignment.justified() && info == 0
			? width - EDGE - identity + IDENTITY : start + IDENTITY;
		float end = nameX + nameWidth;
		float statusX = sx + info - statusWidth;
		if (alignment.mirrored()) {
			return new HudRow(width - start - 3, width - start - 16, width - end, width - end - 4.5f,
				width - statusX - statusWidth, width - sx - extrasWidth);
		}
		return new HudRow(start + 3, start + 8, nameX, end + 4.5f, statusX, sx);
	}
}
