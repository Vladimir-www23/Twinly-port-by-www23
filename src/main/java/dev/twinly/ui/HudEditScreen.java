package dev.twinly.ui;

import com.mojang.blaze3d.platform.InputConstants;
import dev.twinly.TwinlyConfig;
import dev.twinly.L10n;
import java.util.function.IntConsumer;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import org.jspecify.annotations.Nullable;

/** Drag the accounts widget where it should be. Esc or Done saves. */
public final class HudEditScreen extends TwinlyScreen {
	private static final int CONTROL_W = 228;
	private static int controlHeight() {
		return TwinlyConfig.get().hudAlignment.justified() ? 142 : 122;
	}

	static String[] alignments() {
		return new String[] {L10n.t("twinly.settings.hud_left"), L10n.t("twinly.settings.hud_right"),
			L10n.t("twinly.settings.hud_center"), L10n.t("twinly.settings.hud_justified")};
	}

	static String[] edges() {
		return new String[] {L10n.t("twinly.settings.hud_from_right"), L10n.t("twinly.settings.hud_from_left")};
	}

	static void textEdge(int index) {
		TwinlyConfig.get().hudAlignment = index == 0 ? TwinlyConfig.HudAlignment.JUSTIFIED : TwinlyConfig.HudAlignment.JUSTIFIED_LEFT;
	}

	private final PercentControl.Slider panelScale =
			new PercentControl.Slider(this, value -> TwinlyConfig.get().setHudScalePercent(value), dev.twinly.UiScale.OVERLAY_MAX);
	private boolean dragging;
	private float grabX, grabY;

	public HudEditScreen(@Nullable Screen parent) {
		super(L10n.c("twinly.hud_edit.title"), parent);
	}

	@Override
	public void extractBackground(GuiGraphicsExtractor g, int mx, int my, float delta) {
		if (this.minecraft.level == null) this.extractPanorama(g, delta);
		g.fill(0, 0, this.width, this.height, 0x66000000);
	}

	@Override
	protected void draw(GuiGraphicsExtractor g, float delta) {
		HudLayout layout = Hud.currentLayout(true);
		float scale = Gfx.hudScale(layout);
		int width = Gfx.uiWidth(scale), height = Gfx.uiHeight(scale);
		float x = (float) Gfx.mouseX(scale), y = (float) Gfx.mouseY(scale);
		if (dragging) Hud.place(width, height, x - grabX, y - grabY, true);
		int[] b = Hud.bounds(width, height, layout);
		boolean hover = dragging || inside(b, x, y);
		float t = anim.to("hud", hover);
		int previous = Gfx.beginWidget(g, scale);
		try {
			Gfx.round(g, b[0] - 3, b[1] - 3, b[2] + 6, b[3] + 6, 7, frame(t));
			Hud.renderWidget(g, b[0], b[1], true, layout);
		} finally {
			Gfx.endWidget(g, previous);
		}

		int[] controls = controlBounds(b, scale);
		int cx = controls[0], cy = controls[1];
		Gfx.panel(g, cx, cy, CONTROL_W, controls[3], 6, Theme.PANEL, Theme.PANEL_BORDER);
		TwinlyConfig config = TwinlyConfig.get();
		if (controls[3] < controlHeight()) {
			// At maximum scale the HUD can fill almost the entire window. Keep the
			// controls on its outer edge, away from the example names and pings.
			panelScale.draw(g, cx + 153, cy + 13, 72, Gfx.hudScalePercent());
			button(g, cx + CONTROL_W - 67, cy + 4, 62, 18, L10n.t("twinly.btn.done"), Style.PRIMARY, this::onClose);
			return;
		}
		Gfx.textCenter(g, L10n.t("twinly.hud_edit.drag"), Gfx.S, 8, cx + CONTROL_W / 2f, cy + 12, Theme.TEXT);
		String hint = Gfx.ellipsize(L10n.t("twinly.hud_edit.hint"), Gfx.R, 7, CONTROL_W - 12);
		Gfx.textCenter(g, hint, Gfx.R, 7, cx + CONTROL_W / 2f, cy + 24, Theme.TEXT_DIM);
		Gfx.textMid(g, L10n.t("twinly.hud_edit.scale"), Gfx.R, 8, cx + 10, cy + 41, Theme.TEXT);
		panelScale.draw(g, cx + CONTROL_W - 9, cy + 41, 84, Gfx.hudScalePercent());

		// Change alignment while looking at the preview, without leaving this screen.
		centeredPicker(g, cx, cy + 52, alignments(), config.hudAlignment.pickerIndex(),
			i -> config.hudAlignment = TwinlyConfig.HudAlignment.values()[i]);
		int extra = 0;
		if (config.hudAlignment.justified()) {
			centeredPicker(g, cx, cy + 72, edges(), config.hudAlignment.mirrored() ? 1 : 0, HudEditScreen::textEdge);
			extra = 20;
		}
		String[] orientation = {L10n.t("twinly.settings.hud_vertical"), L10n.t("twinly.settings.hud_horizontal")};
		centeredPicker(g, cx, cy + 72 + extra, orientation, config.hudHorizontal ? 1 : 0, i -> config.hudHorizontal = i == 1);
		int by = cy + 96 + extra;
		button(g, cx + 9, by, 66, 18, L10n.t("twinly.hud_edit.top_left"), Style.SECONDARY, () -> anchor(0));
		button(g, cx + 81, by, 66, 18, L10n.t("twinly.hud_edit.top_right"), Style.SECONDARY, () -> anchor(1));
		button(g, cx + 153, by, 66, 18, L10n.t("twinly.btn.done"), Style.PRIMARY, this::onClose);
	}

	private void centeredPicker(GuiGraphicsExtractor g, int x, int y, String[] labels, int selected, IntConsumer set) {
		int width = 2;
		for (String s : labels) width += Math.round(Gfx.width(s, Gfx.S, 7)) + 14;
		segmented(g, x + (CONTROL_W - width) / 2, y, 16, labels, selected, set);
	}

	private int[] controlBounds(int[] widget, float scale) {
		return controlBounds(uiW, uiH, widget, scale / ui);
	}

	/** Both drawing and hit-testing must compare the two rectangles in the same units. */
	static int[] controlBounds(int sw, int sh, int[] widget, float ratio) {
		int x = (sw - CONTROL_W) / 2;
		int h = controlHeight();
		int y = (sh - h) / 2;
		int left = Math.round(widget[0] * ratio), top = Math.round(widget[1] * ratio);
		int right = Math.round((widget[0] + widget[2]) * ratio), bottom = Math.round((widget[1] + widget[3]) * ratio);
		if (x < right + 4 && x + CONTROL_W > left - 4 && y < bottom + 4 && y + h > top - 4) {
			if (sh - bottom >= h + 8) y = sh - h - 4;
			else if (top >= h + 8) y = 4;
			else if (sw - right >= CONTROL_W + 8) x = sw - CONTROL_W - 4;
			else if (left >= CONTROL_W + 8) x = 4;
			else {
				h = 26;
				y = sh - bottom > top + 8 ? sh - h - 2 : 2;
			}
		}
		return new int[] {x, y, CONTROL_W, h};
	}

	private static void anchor(float x) {
		TwinlyConfig.get().hudX = x;
		TwinlyConfig.get().hudY = 0;
	}

	private static boolean inside(int[] box, double x, double y) {
		return x >= box[0] && y >= box[1] && x < box[0] + box[2] && y < box[1] + box[3];
	}

	private static int frame(float t) {
		return net.minecraft.util.ARGB.multiplyAlpha(Theme.ACCENT_SOFT, 0.5f + t * 0.8f);
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		if (dragging || dragging(panelScale)) return true;
		if (event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
			updateUnits();
			HudLayout layout = Hud.currentLayout(true);
			float scale = Gfx.hudScale(layout);
			double mx = Gfx.mouseX(scale), my = Gfx.mouseY(scale);
			int[] b = Hud.bounds(Gfx.uiWidth(scale), Gfx.uiHeight(scale), layout);
			if (inside(controlBounds(b, scale), Gfx.mouseX(ui), Gfx.mouseY(ui))) return super.mouseClicked(event, doubleClick);
			if (inside(b, mx, my)) {
				focus(null);
				dragging = true;
				grabX = (float) mx - b[0];
				grabY = (float) my - b[1];
				return true;
			}
		}
		return super.mouseClicked(event, doubleClick);
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		if (dragging && event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
			dragging = false;
			TwinlyConfig.save();
			return true;
		}
		return super.mouseReleased(event);
	}

	@Override
	public void onClose() {
		TwinlyConfig.save();
		super.onClose();
	}
}
