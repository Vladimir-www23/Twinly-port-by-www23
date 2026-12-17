package dev.twinly.ui;

import dev.twinly.L10n;
import dev.twinly.TwinlyConfig;
import static dev.twinly.UiScale.MAX;
import static dev.twinly.UiScale.MIN;
import java.util.function.IntConsumer;
import net.minecraft.client.gui.GuiGraphicsExtractor;

final class PercentControl {
	private PercentControl() {}

	static int valueAt(double x, int start, int width) {
		return valueAt(x, start, width, MAX);
	}

	static int valueAt(double x, int start, int width, int max) {
		double fraction = Math.clamp((x - start) / width, 0, 1);
		return MIN + (int) Math.round(fraction * (max - MIN));
	}

	private static void track(TwinlyScreen screen, GuiGraphicsExtractor g, int start, float mid,
			int trackWidth, int percent, int max, IntConsumer change) {
		int y = Math.round(mid) - 8;
		screen.iconButton(g, start - 19, y, 16, Icon.REMOVE, Theme.TEXT_DIM, Theme.TEXT,
			() -> change.accept(Math.max(MIN, percent - 5)));
		screen.iconButton(g, start + trackWidth + 3, y, 16, Icon.ADD, Theme.TEXT_DIM, Theme.TEXT,
			() -> change.accept(Math.min(max, percent + 5)));
		float filled = trackWidth * (percent - MIN) / (float) (max - MIN);
		Gfx.round(g, start, mid - 2, trackWidth, 4, 2, Theme.CONTROL);
		Gfx.round(g, start, mid - 2, filled, 4, 2, Theme.ACCENT);
		Gfx.circle(g, start + filled, mid, 3, Theme.ACCENT_HI);
	}

	/** Each scale control has its own drag identity and numeric draft. */
	static final class Slider implements TwinlyScreen.Drag {
		private final TwinlyScreen screen;
		private final IntConsumer apply;
		private final int max;
		private final TwinlyScreen.TextField digits = new TwinlyScreen.TextField(4, cp -> cp >= '0' && cp <= '9');
		private int start, width, displayed;

		Slider(TwinlyScreen screen, IntConsumer apply) {
			this(screen, apply, MAX);
		}

		Slider(TwinlyScreen screen, IntConsumer apply, int max) {
			this.screen = screen;
			this.max = max;
			this.apply = apply;
			digits.onEnter = () -> {
				int value = exact(digits.value, max);
				if (digits.value.isEmpty()) {
					screen.focus(null);
				} else if (value >= 0) {
					screen.focus(null);
					commit(value);
				}
			};
			digits.onTab = digits.onEnter;
		}

		static int exact(String input) {
			return exact(input, MAX);
		}

		static int exact(String input, int max) {
			if (input.isEmpty() || input.length() > 3) return -1;
			int value = 0;
			for (int i = 0; i < input.length(); i++) {
				char digit = input.charAt(i);
				if (digit < '0' || digit > '9') return -1;
				value = value * 10 + digit - '0';
			}
			return value < MIN || value > max ? -1 : value;
		}

		private void commit(int value) {
			apply.accept(value);
			TwinlyConfig.save();
		}

		@Override
		public void release(double x, double y) {
			// A click and a rapid drag can both finish before the next render pass.
			commit(valueAt(x, start, width, max));
		}

		int preview(int percent) {
			return screen.dragging(this) && width > 0 ? valueAt(Gfx.mouseX(screen.ui), start, width, max) : percent;
		}

		void draw(GuiGraphicsExtractor g, int right, float mid, int trackWidth, int percent) {
			width = trackWidth;
			start = right - width - 19;
			displayed = preview(percent);
			int x = start - 58, y = Math.round(mid) - 8;
			boolean hover = !(screen instanceof HubScreen hub && hub.hasModal()) && screen.hovered(x, y, 36, 16);
			if (screen.focused == digits) {
				screen.field(g, digits, x, y, 36, 16, Integer.toString(percent));
				boolean invalid = !digits.value.isEmpty() && exact(digits.value, max) < 0;
				Gfx.textRight(g, "%", Gfx.S, 7, x + 33, mid, invalid ? Theme.DANGER : Theme.TEXT_DIM);
				if (invalid) Gfx.rect(g, x + 5, y + 15, 26, 1, Theme.DANGER);
			} else {
				Gfx.round(g, x, y, 36, 16, 4, hover ? Theme.CONTROL_HOVER : Theme.CONTROL);
				Gfx.textCenter(g, displayed + "%", Gfx.S, 8, x + 18, mid, screen.dragging(this) ? Theme.ACCENT_HI : Theme.TEXT);
				screen.hit(x, y, 36, 16, () -> {
					digits.value = "";
					screen.focus(digits);
				});
			}
			if (hover) screen.tooltip(L10n.t("twinly.settings.scale_input", max));
			track(screen, g, start, mid, width, displayed, max, this::commit);
			screen.dragHit(start - 2, y, width + 4, 16, this);
		}
	}
}
