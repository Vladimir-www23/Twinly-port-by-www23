package dev.twinly.ui;

import dev.twinly.L10n;
import dev.twinly.TwinlyConfig;
import java.awt.Color;
import java.util.Locale;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.util.ARGB;
import org.jspecify.annotations.Nullable;

/** Local draft: neither the live menu nor its settings are touched until Save. */
final class PaletteEditorModal implements HubModal {
	private static final String[] KEYS = {"panel", "control", "hover", "accent", "highlight", "logo_start", "logo_end"};
	private static final int BOX_H = 66;
	private final HubScreen hub;
	private final TwinlyConfig config = TwinlyConfig.get();
	private final MenuPalettes themes = config.menuPalettes;
	private final MenuPalettes.Entry base;
	private final @Nullable String editing;
	private final TwinlyScreen.TextField name = new TwinlyScreen.TextField(MenuPalettes.NAME_LIMIT, HubScreen::chatChar);
	private final TwinlyScreen.TextField hex = new TwinlyScreen.TextField(7,
		c -> c == '#' || c >= '0' && c <= '9' || c >= 'a' && c <= 'f' || c >= 'A' && c <= 'F');
	private final int[] colors;
	private final float[] hsv = new float[3];
	private int selected, pickerX, pickerY, pickerW;
	private boolean suggested;
	private final TwinlyScreen.Drag shade = (x, y) -> choose(hsv[0], horizontal(x), vertical(y));
	private final TwinlyScreen.Drag hue = (x, y) -> choose(horizontal(x), hsv[1], hsv[2]);

	PaletteEditorModal(HubScreen hub, MenuPalettes.Entry base, boolean edit) {
		this.hub = hub;
		this.base = base;
		editing = edit && !base.builtin() ? base.id() : null;
		this.suggested = editing == null || themes.visible(base);
		colors = base.colors().clone();
		name.value = editing == null ? "" : base.name();
		name.onEnter = name.onTab = () -> hub.focus(hex);
		hex.onTab = () -> hub.focus(name);
		hex.onEnter = () -> { if (parseHex(hex.value) != -1) hub.focus(null); };
		hex.onChange = () -> {
			int rgb = parseHex(hex.value);
			if (rgb != -1) {
				colors[selected] = withAlpha(selected, rgb);
				updateHsv(rgb);
			}
		};
		selectColor(3);
	}

	static String t(String key) { return L10n.t("twinly.palette." + key); }

	static int parseHex(String text) {
		if (text.startsWith("#")) text = text.substring(1);
		if (text.length() != 6) return -1;
		try {
			int value = Integer.parseUnsignedInt(text, 16);
			return text.charAt(0) == '+' ? -1 : value;
		} catch (NumberFormatException invalid) {
			return -1;
		}
	}

	private void selectColor(int index) {
		selected = index;
		hex.value = format(colors[selected]);
		updateHsv(colors[selected]);
	}

	private static int withAlpha(int index, int rgb) {
		return (index == 0 ? 0xF5000000 : 0xFF000000) | (rgb & 0xFFFFFF);
	}

	private static String format(int rgb) {
		return String.format(Locale.ROOT, "#%06X", rgb & 0xFFFFFF);
	}

	private void updateHsv(int color) {
		float previous = hsv[0];
		Color.RGBtoHSB(color >> 16 & 255, color >> 8 & 255, color & 255, hsv);
		if (hsv[1] == 0) hsv[0] = previous;
	}

	private void choose(float h, float s, float v) {
		hsv[0] = h;
		hsv[1] = s;
		hsv[2] = v;
		colors[selected] = withAlpha(selected, Color.HSBtoRGB(h, s, v));
		hex.value = format(colors[selected]);
	}

	private float horizontal(double x) { return Math.clamp((float) (x - pickerX) / (pickerW - 1), 0, 1); }
	private float vertical(double y) { return 1 - Math.clamp((float) (y - pickerY) / (BOX_H - 1), 0, 1); }

	private @Nullable String error() {
		if (!MenuPalettes.validName(name.value)) return t("enter_name");
		if (themes.duplicate(name.value, editing)) return t("duplicate");
		if (parseHex(hex.value) < 0) return t("bad_hex");
		return null;
	}

	private void save() {
		if (error() != null) return;
		themes.save(config, editing, name.value, colors, suggested);
		TwinlyConfig.save();
		hub.closeModal();
	}

	@Override public int width() { return 352; }
	@Override public int height() { return 222; }

	@Override
	public void draw(GuiGraphicsExtractor g, int x, int y, int w, int h) {
		hub.modalHeader(g, x, y, w, t(editing == null ? "new" : "edit"));
		int right = x + w - 13;
		hub.field(g, name, x + 13, y + 31, w - 125, 19, t("name"));
		hub.button(g, right - 93, y + 31, 93, 19, t("all"), Icon.LIST, TwinlyScreen.Style.SECONDARY, true,
			() -> hub.openModal(new PaletteListModal(hub, this)));
		int leftW = Math.max(111, (w - 32) * 42 / 100);
		pickerX = x + leftW + 21;
		pickerY = y + 56;
		pickerW = right - pickerX;

		float hueNow = hub.dragging(hue) ? horizontal(Gfx.mouseX(hub.ui)) : hsv[0];
		float satNow = hub.dragging(shade) ? horizontal(Gfx.mouseX(hub.ui)) : hsv[1];
		float valNow = hub.dragging(shade) ? vertical(Gfx.mouseY(hub.ui)) : hsv[2];
		boolean dragging = hub.dragging(hue) || hub.dragging(shade);
		int preview = dragging ? withAlpha(selected, Color.HSBtoRGB(hueNow, satNow, valNow)) : colors[selected];
		for (int i = 0; i < colors.length; i++) {
			int row = y + 55 + i * 16;
			int lx = x + 13;
			boolean active = selected == i;
			boolean over = hub.hovered(lx, row, leftW, 15);
			if (active || over) Gfx.round(g, lx, row, leftW, 15, 4, active ? Theme.CONTROL : Theme.CONTROL_HOVER);
			Gfx.circle(g, lx + 9, row + 7.5f, 5.5f, active ? Theme.TEXT : Theme.ROW_BORDER);
			Gfx.circle(g, lx + 9, row + 7.5f, 4.5f, active ? preview : colors[i]);
			String label = t(KEYS[i]);
			Gfx.textMid(g, Gfx.ellipsize(label, Gfx.R, 8, leftW - 20), Gfx.R, 8, lx + 19, row + 7.5f, active ? Theme.TEXT : Theme.TEXT_DIM);
			int idx = i;
			hub.hit(lx, row, leftW, 15, () -> selectColor(idx));
			if (over) hub.tooltip(label + "  " + format(colors[i]));
		}

		drawPicker(g, hueNow, satNow, valNow);
		int by = y + 146;
		if (dragging) Gfx.textMid(g, format(preview), Gfx.S, 8, pickerX + 7, by + 9, Theme.TEXT);
		else {
			hub.field(g, hex, pickerX, by, 66, 19, "#RRGGBB");
			hub.iconButton(g, pickerX + 67, by + 1, 16, Icon.CLOSE, Theme.TEXT_DIM, Theme.TEXT, t("clear_hex"),
				() -> { hex.value = ""; hub.focus(hex); });
		}
		int px = pickerX + 87;
		drawSample(g, px, by, right - px, preview);
		int markY = y + 174;
		hub.checkbox(g, "suggestPalette", x + 15, markY, suggested);
		Gfx.textMid(g, t("suggest"), Gfx.R, 8, x + 31, markY + 5, Theme.TEXT);
		hub.hit(x + 12, markY - 2, w - 24, 14, () -> suggested = !suggested);

		int bottom = y + h - 30;
		String error = error();
		if (error == null) {
			hub.button(g, x + 10, bottom, 78, 19, L10n.t("twinly.btn.reset"), TwinlyScreen.Style.GHOST, () -> {
				System.arraycopy(base.colors(), 0, colors, 0, colors.length);
				selectColor(selected);
			});
		} else {
			Gfx.textMid(g, Gfx.ellipsize(error, Gfx.R, 7, w - 174), Gfx.R, 7, x + 14, bottom + 9,
				name.value.isBlank() ? Theme.TEXT_DIM : Theme.WARN);
		}
		hub.button(g, right - 144, bottom, 68, 19, L10n.t("twinly.btn.cancel"), TwinlyScreen.Style.SECONDARY, hub::closeModal);
		hub.button(g, right - 70, bottom, 70, 19, L10n.t("twinly.btn.save"), 0, TwinlyScreen.Style.PRIMARY, error == null, this::save);
	}

	private void drawPicker(GuiGraphicsExtractor g, float h, float s, float v) {
		int x = pickerX, y = pickerY, w = pickerW;
		int strip = y + BOX_H + 6;
		// One vertical gradient per layout column; no texture registration per frame.
		for (int i = 0; i < w; i++) {
			float f = i / (w - 1f);
			g.fillGradient(x + i, y, x + i + 1, y + BOX_H, Color.HSBtoRGB(h, f, 1), 0xFF000000);
			g.fill(x + i, strip, x + i + 1, strip + 10, Color.HSBtoRGB(f, 1, 1));
		}
		float sx = x + s * (w - 1), sy = y + (1 - v) * (BOX_H - 1);
		Gfx.circle(g, sx, sy, 3.5f, 0xFF111111);
		Gfx.circle(g, sx, sy, 2.5f, 0xFFFFFFFF);
		Gfx.circle(g, sx, sy, 1.5f, Color.HSBtoRGB(h, s, v));
		float hx = x + h * (w - 1);
		Gfx.rect(g, hx - 1.5f, strip - 1, 3, 12, 0xFF111111);
		Gfx.rect(g, hx - .5f, strip, 1, 10, 0xFFFFFFFF);
		hub.dragHit(x, y, w, BOX_H, shade);
		hub.dragHit(x, strip - 1, w, 12, hue);
	}

	private void drawSample(GuiGraphicsExtractor g, int x, int y, int width, int preview) {
		Gfx.panel(g, x, y, width, 19, 4, selected == 0 ? preview : colors[0], Theme.PANEL_BORDER);
		for (int i = 0; i < 3; i++) {
			int idx = 1 + i;
			float bar = (width - 8) / 4f;
			Gfx.round(g, x + 3 + i * bar, y + 4, bar - 1, 11, 2, selected == idx ? preview : colors[idx]);
		}
		Gfx.circle(g, x + width - 9, y + 9, 4, selected == 4 ? preview : colors[4]);
		int start = selected == 5 ? preview : colors[5], end = selected == 6 ? preview : colors[6];
		for (int i = 0; i < width - 6; i++) {
			Gfx.rect(g, x + 3 + i, y + 16, 1, 1.5f, ARGB.srgbLerp(i / (float) (width - 7), start, end));
		}
		if (hub.hovered(x, y, width, 19)) hub.tooltip(t("preview"));
	}
}
