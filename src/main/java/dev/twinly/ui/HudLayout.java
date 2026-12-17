package dev.twinly.ui;

import dev.twinly.TwinlyConfig;
import dev.twinly.TwinlyConfig.HudAlignment;
import org.jspecify.annotations.Nullable;

/** Shared geometry for the HUD and the position editor, in unscaled widget units. */
record HudLayout(int count, int columns, int cellWidth, int cellHeight, int gap,
		int width, int entriesHeight, int height, HudAlignment alignment, boolean stacked, boolean destinations) {
	static final int LIMIT = 9;
	static final int HEADER = 19;

	static HudLayout of(TwinlyConfig config, int live, boolean preview) {
		return of(config, live, preview, false);
	}

	/** Font measurements are supplied by Hud, independent of these pure layout calculations. */
	record Fit(float name, float subtitle, float status, int minPanel) {}

	static HudLayout of(TwinlyConfig config, int live, boolean preview, boolean destinations) {
		return of(config, live, preview, destinations, null);
	}

	static HudLayout of(TwinlyConfig config, int live, boolean preview, boolean destinations, @Nullable Fit fit) {
		int count = preview ? 2 : live;
		int slots = Math.min(count, LIMIT);
		boolean horizontal = config.hudHorizontal;
		HudAlignment alignment = config.hudAlignment;

		// Reserve stable slots; changing values must not make the panel jump or change scale.
		int extras = HudMetrics.width(config, false);
		int secondary = HudMetrics.width(config, true);
		boolean stacked = alignment == HudAlignment.CENTER && (extras > 0 || config.hudPing);
		int cellWidth = stacked ? Math.max(140, 75 + extras) : 150 + extras;
		int minPanel = 140;
		if (fit != null && alignment.fitsContent()) {
			// Compact side layouts can shrink, never expand beyond the old long-name limit.
			cellWidth = Math.min(cellWidth, HudRow.sideWidth(fit.name(), fit.subtitle(), fit.status(), extras));
			minPanel = Math.clamp(fit.minPanel(), 54, 140);
		}
		int cellHeight = stacked ? 26 : horizontal ? 20 : 16;
		if (destinations) cellHeight += HudRow.SUBTITLE;
		if (secondary > 0) {
			cellWidth = Math.max(cellWidth, secondary + 16);
			cellHeight += HudMetrics.SECOND_LINE;
		}
		int gap = horizontal ? 4 : 0;
		// Wrap crowded horizontal panels instead of shrinking nine cards into a single unreadable strip.
		int columns = horizontal ? Math.max(1, Math.min(slots, Math.max(2, 640 / (cellWidth + gap)))) : 1;
		int rows = (slots + columns - 1) / columns;
		if (columns == 1) cellWidth = Math.max(cellWidth, minPanel - 2 * gap);
		int width = Math.max(minPanel, columns * (cellWidth + gap) + gap);
		int entries = rows * (cellHeight + gap) + gap;
		int height = HEADER + entries + (count > LIMIT ? 11 : 0) + (hints(config, count) ? 13 : 0) + 3;
		return new HudLayout(count, columns, cellWidth, cellHeight, gap, width, entries, height, alignment, stacked, destinations);
	}

	static boolean hints(TwinlyConfig config, int live) {
		return live > 1 && config.hudHints && !"OFF".equals(config.switchModifier);
	}

	int slots() {
		return Math.min(count, LIMIT);
	}

	int rowY(int index) {
		return HEADER + gap + (index / columns) * (cellHeight + gap);
	}

	int rowColumns(int index) {
		return Math.min(columns, slots() - (index / columns) * columns);
	}

	int widthAt(int index) {
		return alignment.justified()
			? (width - gap) / rowColumns(index) - gap : cellWidth;
	}

	int columnX(int index) {
		int cols = rowColumns(index);
		int span = widthAt(index) + gap;
		int offset = switch (alignment) {
			case LEFT, JUSTIFIED, JUSTIFIED_LEFT -> gap;
			case RIGHT -> width - cols * span;
			case CENTER -> (width - cols * span + gap) / 2;
		};
		return offset + index % columns * span;
	}
}
