package dev.twinly.ui;

import java.util.function.IntConsumer;
import net.minecraft.client.gui.GuiGraphicsExtractor;

final class PercentControl {
	private PercentControl() {}

	static void draw(TwinlyScreen screen, GuiGraphicsExtractor g, int right, float mid,
			int trackWidth, int percent, int minimum, int maximum, IntConsumer change) {
		int left = right - trackWidth - 38;
		int y = Math.round(mid) - 8;
		Gfx.textRight(g, percent + "%", Gfx.S, 8, left - 6, mid, Theme.TEXT);
		screen.iconButton(g, left, y, 16, Icon.REMOVE, Theme.TEXT_DIM, Theme.TEXT,
			() -> change.accept(Math.max(minimum, percent - 5)));
		screen.iconButton(g, right - 16, y, 16, Icon.ADD, Theme.TEXT_DIM, Theme.TEXT,
			() -> change.accept(Math.min(maximum, percent + 5)));
		int start = left + 19;
		float filled = trackWidth * (percent - minimum) / (float) (maximum - minimum);
		Gfx.round(g, start, mid - 2, trackWidth, 4, 2, Theme.CONTROL);
		Gfx.round(g, start, mid - 2, filled, 4, 2, Theme.ACCENT);
		Gfx.circle(g, start + filled, mid, 3, Theme.ACCENT_HI);
		screen.hit(start - 2, y, trackWidth + 4, 16, () -> {
			double fraction = Math.clamp((Gfx.mouseX(screen.ui) - start) / trackWidth, 0, 1);
			change.accept(minimum + (int) Math.round(fraction * (maximum - minimum)));
		});
	}
}
