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

	static float nameLimit(int width, boolean stacked, boolean mark, float info) {
		return width - EDGE * 2 - IDENTITY - (mark ? DOT : 0) - (stacked || info == 0 ? 0 : info + SEPARATION);
	}

	static HudRow of(HudAlignment alignment, int width, boolean stacked, float nameWidth, boolean mark,
			float statusWidth, float extrasWidth) {
		float identity = IDENTITY + nameWidth + (mark ? DOT : 0);
		float info = infoWidth(statusWidth, extrasWidth);
		float content = identity + (stacked || info == 0 ? 0 : SEPARATION + info);
		// Compact side rows stay together; centered rows form two independently centered groups.
		// Justified rows explicitly anchor the controls at the opposite edge, including a short last row.
		float start = alignment == HudAlignment.CENTER ? (width - content) / 2 : EDGE;
		float sx = stacked ? (width - info) / 2 :
			alignment == HudAlignment.JUSTIFIED ? width - EDGE - info : start + content - info;
		float nameX = alignment == HudAlignment.JUSTIFIED && info == 0
			? width - EDGE - identity + IDENTITY : start + IDENTITY;
		float end = nameX + nameWidth;
		float statusX = sx + info - statusWidth;
		if (alignment == HudAlignment.RIGHT) {
			return new HudRow(width - start - 3, width - start - 16, width - end, width - end - 4.5f,
				width - statusX - statusWidth, width - sx - extrasWidth);
		}
		return new HudRow(start + 3, start + 8, nameX, end + 4.5f, statusX, sx);
	}
}
