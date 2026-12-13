package dev.twinly.ui;

import dev.twinly.TwinlyConfig;
import net.minecraft.util.ARGB;

/** Background, controls and accent used by each Twinly color scheme. */
public final class Theme {
	private Theme() {}

	public enum Palette {
		BLUE(0xF50D1421, 0xFF202C42, 0xFF2A3954, 0xFF315DC2, 0xFF6195EE, 0xFF345ACE, 0xFF43BCF3),
		GREEN(0xF50D1B17, 0xFF1D332A, 0xFF29473A, 0xFF24815C, 0xFF47CB93, 0xFF1D8173, 0xFFA9EF70),
		VIOLET(0xF5151021, 0xFF292139, 0xFF382D4A, 0xFF6551BA, 0xFF9D86ED, 0xFF6E42DE, 0xFFE795F9),
		ORANGE(0xF51E1511, 0xFF34261F, 0xFF493329, 0xFFA34D28, 0xFFE88750, 0xFFBF4D33, 0xFFFFB75B),
		PINK(0xF51F101B, 0xFF382031, 0xFF503047, 0xFFAC376A, 0xFFFF8ABE, 0xFFDD367D, 0xFFFFAAD7),
		MONOCHROME(0xF5101010, 0xFF282828, 0xFF3B3B3B, 0xFF636363, 0xFFF2F2F2, 0xFFFFFFFF, 0xFF303030);

		final int panel;
		final int control;
		final int controlHover;
		final int accent;
		final int accentHi;
		final int logoStart;
		final int logoEnd;

		Palette(int panel, int control, int controlHover, int accent, int accentHi, int logoStart, int logoEnd) {
			this.panel = panel;
			this.control = control;
			this.controlHover = controlHover;
			this.accent = accent;
			this.accentHi = accentHi;
			this.logoStart = logoStart;
			this.logoEnd = logoEnd;
		}
	}

	private static Palette palette = Palette.BLUE;
	public static final int SCRIM = 0x8C040407;
	public static int PANEL = palette.panel;
	static int logoStart = palette.logoStart, logoEnd = palette.logoEnd;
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
		logoStart = value.logoStart;
		logoEnd = value.logoEnd;
		PANEL = value.panel;
		CONTROL = value.control;
		CONTROL_HOVER = value.controlHover;
		ACCENT = value.accent;
		ACCENT_HI = value.accentHi;
		ACCENT_SOFT = ARGB.multiplyAlpha(value.accent, 0.18f);
	}

	static void select(int[] colors) {
		PANEL = colors[0];
		CONTROL = colors[1];
		CONTROL_HOVER = colors[2];
		ACCENT = colors[3];
		ACCENT_HI = colors[4];
		ACCENT_SOFT = ARGB.multiplyAlpha(ACCENT, 0.18f);
		logoStart = colors[5];
		logoEnd = colors[6];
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
