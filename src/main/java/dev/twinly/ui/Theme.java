package dev.twinly.ui;

import dev.twinly.TwinlyConfig;
import net.minecraft.util.ARGB;

/** Background, controls and accent used by each Twinly color scheme. */
public final class Theme {
	private Theme() {}

	public enum Palette {
		BLUE(0xF50D1421, 0xFF202C42, 0xFF2A3954, 0xFF315DC2, 0xFF6195EE),
		GREEN(0xF50D1B17, 0xFF1D332A, 0xFF29473A, 0xFF24815C, 0xFF47CB93),
		VIOLET(0xF5151021, 0xFF292139, 0xFF382D4A, 0xFF6551BA, 0xFF9D86ED),
		ORANGE(0xF51E1511, 0xFF34261F, 0xFF493329, 0xFFA34D28, 0xFFE88750),
		PINK(0xF51F101B, 0xFF382031, 0xFF503047, 0xFFAC376A, 0xFFFF8ABE),
		MONOCHROME(0xF5101010, 0xFF282828, 0xFF3B3B3B, 0xFF636363, 0xFFF2F2F2);

		final int panel;
		final int control;
		final int controlHover;
		final int accent;
		final int accentHi;

		Palette(int panel, int control, int controlHover, int accent, int accentHi) {
			this.panel = panel;
			this.control = control;
			this.controlHover = controlHover;
			this.accent = accent;
			this.accentHi = accentHi;
		}
	}

	private static Palette palette = Palette.BLUE;
	public static final int SCRIM = 0x8C040407;
	public static int PANEL = palette.panel;
	static int destination = palette.accentHi;
	public static final int PANEL_BORDER = 0x16FFFFFF;
	public static final int ROW = 0xFF15151D;
	public static final int ROW_HOVER = 0xFF1B1B25;
	public static final int ROW_BORDER = 0x0DFFFFFF;
	public static final int FIELD = 0xFF0A0A0F;
	public static int CONTROL = palette.control;
	public static int CONTROL_HOVER = palette.controlHover;

	public static int ACCENT = palette.accent;
	public static int ACCENT_HI = palette.accentHi;
	public static int ACCENT_SOFT = ARGB.multiplyAlpha(palette.accent, 0.18f);

	public static final int TEXT = 0xFFF0F0F5;
	public static final int TEXT_DIM = 0xFF9595A6;
	public static final int TEXT_MUTED = 0xFF5B5B6B;

	public static final int OK = 0xFF34D399;
	public static final int WARN = 0xFFF5B942;
	public static final int DANGER = 0xFFF2546B;
	public static final int INFO = 0xFF5AA9FF;
	public static final int TRACK = 0xFF2A2A36;

	public static Palette palette() {
		return palette;
	}

	public static void select(Palette value) {
		palette = value;
		PANEL = value.panel;
		CONTROL = value.control;
		CONTROL_HOVER = value.controlHover;
		ACCENT = value.accent;
		ACCENT_HI = value.accentHi;
		destination = ACCENT_HI;
		ACCENT_SOFT = ARGB.multiplyAlpha(value.accent, 0.18f);
	}

	static void select(int[] colors) {
		PANEL = colors[0];
		CONTROL = colors[1];
		CONTROL_HOVER = colors[2];
		ACCENT = colors[3];
		ACCENT_HI = colors[4];
		destination = readableHighlight(PANEL, ACCENT_HI);
		ACCENT_SOFT = ARGB.multiplyAlpha(ACCENT, 0.18f);
	}

	/** Choose once on palette selection. Keep custom highlights unless they disappear into the panel. */
	private static int readableHighlight(int background, int highlight) {
		double base = luminance(background);
		double color = luminance(highlight);
		if ((Math.max(base, color) + .05) / (Math.min(base, color) + .05) >= 4.5) return highlight;
		return base < .18 ? 0xFFFFFFFF : 0xFF000000;
	}

	private static double luminance(int rgb) {
		return .2126 * linear(rgb >> 16) + .7152 * linear(rgb >> 8) + .0722 * linear(rgb);
	}

	private static double linear(int channel) {
		double value = (channel & 255) / 255.0;
		return value <= .04045 ? value / 12.92 : Math.pow((value + .055) / 1.055, 2.4);
	}

	public static int ping(int ms) {
		return signalColor(TwinlyConfig.get().pingBars(ms));
	}

	static int signalColor(int bars) {
		return switch (bars) {
			case 5, 4 -> OK;
			case 3, 2 -> WARN;
			case 1 -> DANGER;
			default -> TEXT_MUTED;
		};
	}
}
