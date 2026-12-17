package dev.twinly.ui;

import com.mojang.blaze3d.platform.InputConstants;
import dev.twinly.L10n;
import dev.twinly.TwinlyConfig;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;

/** Shared drag controls for two independent overlays. Both previews are local samples only. */
final class NotificationEditScreen extends TwinlyScreen {
	private static final int W = 248, H = 90;
	private final boolean banner;
	private final PercentControl.Slider scaleSlider;
	private NotificationLayout preview;
	private int panelX, panelY;
	private boolean moving;
	private float grabX, grabY;
	private long sampleStarted = System.currentTimeMillis();
	private int sampleSeconds;

	NotificationEditScreen(Screen parent) {
		this(parent, false);
	}

	NotificationEditScreen(Screen parent, boolean banner) {
		super(L10n.c(banner ? "twinly.banner.title" : "twinly.notification.title"), parent);
		this.banner = banner;
		scaleSlider = new PercentControl.Slider(this, value -> {
			if (banner) TwinlyConfig.get().bannerScalePercent = value;
			else TwinlyConfig.get().notificationScalePercent = value;
		}, banner ? dev.twinly.UiScale.OVERLAY_MAX : dev.twinly.UiScale.MAX);
	}

	@Override
	public void extractBackground(GuiGraphicsExtractor g, int mx, int my, float delta) {
		if (minecraft.level == null) extractPanorama(g, delta);
		g.fill(0, 0, width, height, 0x66000000);
	}

	private int percent(TwinlyConfig c) {
		return banner ? c.bannerScalePercent : c.notificationScalePercent;
	}

	private float overlayScale() {
		if (!dragging(scaleSlider)) return banner ? Gfx.bannerScale() : Gfx.notificationScale();
		int previewPercent = scaleSlider.preview(percent(TwinlyConfig.get()));
		return banner ? Gfx.bannerScale(previewPercent) : Gfx.notificationLimits(minecraft.getWindow()).pixels(previewPercent);
	}

	@Override
	protected void draw(GuiGraphicsExtractor g, float delta) {
		TwinlyConfig c = TwinlyConfig.get();
		float scale = overlayScale();
		int sw = Gfx.uiWidth(scale), sh = Gfx.uiHeight(scale);
		if (moving) move(scale);
		int previous = Gfx.beginWidget(g, scale);
		try {
			if (banner) {
				preview = SwitchBanner.draw(g, sw, sh, null, 1, 1);
			} else {
				long now = System.currentTimeMillis();
				if (sampleSeconds != c.notificationSeconds) {
					sampleStarted = now;
					sampleSeconds = c.notificationSeconds;
				}
				long life = Notifications.lifetimeMs();
				float progress = 1f - Math.floorMod(now - sampleStarted, life) / (float) life;
				preview = Notifications.preview(g, sw, sh, progress);
			}
		} finally {
			Gfx.endWidget(g, previous);
		}
		// Don't move a slider under the pointer while it is captured.
		if (!dragging(scaleSlider)) {
			panelX = (uiW - W) / 2;
			panelY = (uiH - H) / 2;
			float ratio = scale / ui;
			int left = Math.round(preview.x() * ratio), top = Math.round(preview.y() * ratio);
			int right = Math.round((preview.x() + preview.width()) * ratio);
			int bottom = Math.round((preview.y() + preview.height()) * ratio);
			if (left < panelX + W + 5 && right > panelX - 5 && top < panelY + H + 5 && bottom > panelY - 5) {
				panelY = top > uiH - bottom ? 4 : uiH - H - 4;
			}
		}
		int x = panelX, y = panelY;
		Gfx.panel(g, x, y, W, H, 6, Theme.PANEL, Theme.PANEL_BORDER);
		String drag = L10n.t(banner ? "twinly.banner.drag" : "twinly.notification.drag");
		Gfx.textCenter(g, drag, Gfx.S, 8, x + W / 2f, y + 12, Theme.TEXT);
		Gfx.textMid(g, L10n.t("twinly.hud_edit.scale"), Gfx.R, 8, x + 10, y + 30, Theme.TEXT);
		scaleSlider.draw(g, x + W - 10, y + 30, 86, percent(c));
		String[] labels = banner ? SwitchBanner.styles() : HudEditScreen.alignments();
		int total = 2;
		for (String label : labels) total += Math.round(Gfx.width(label, Gfx.S, 7)) + 14;
		int at = x + (W - total) / 2;
		if (banner) {
			segmented(g, at, y + 43, 16, labels, c.bannerStyle.ordinal(),
				index -> c.bannerStyle = TwinlyConfig.BannerStyle.values()[index]);
			button(g, x + 10, y + 65, 82, 18, L10n.t("twinly.btn.reset"), Style.SECONDARY, c::resetBannerPosition);
		} else {
			segmented(g, at, y + 43, 16, labels, c.notificationAlignment.ordinal(),
				index -> c.notificationAlignment = TwinlyConfig.HudAlignment.values()[index]);
			Gfx.textMid(g, L10n.t("twinly.notification.duration"), Gfx.R, 8, x + 10, y + 74, Theme.TEXT);
			duration(this, g, x + 155, y + 74, c);
		}
		button(g, x + W - 76, y + 65, 66, 18, L10n.t("twinly.btn.done"), Style.PRIMARY, this::onClose);
	}

	static void duration(TwinlyScreen screen, GuiGraphicsExtractor g, int right, int mid, TwinlyConfig c) {
		int value = c.notificationSeconds;
		Gfx.textCenter(g, L10n.t("twinly.notification.seconds", value), Gfx.S, 8, right - 38, mid, Theme.TEXT);
		screen.iconButton(g, right - 76, mid - 8, 16, Icon.REMOVE, value > 1 ? Theme.TEXT_DIM : Theme.TEXT_MUTED,
			value > 1 ? Theme.TEXT : Theme.TEXT_MUTED, () -> seconds(c, value - 1));
		screen.iconButton(g, right - 16, mid - 8, 16, Icon.ADD, value < 30 ? Theme.TEXT_DIM : Theme.TEXT_MUTED,
			value < 30 ? Theme.TEXT : Theme.TEXT_MUTED, () -> seconds(c, value + 1));
	}

	private static void seconds(TwinlyConfig c, int seconds) {
		c.notificationSeconds = Math.clamp(seconds, 1, 30);
		TwinlyConfig.save();
	}

	private void move(float scale) {
		int sw = Gfx.uiWidth(scale);
		int sh = Gfx.uiHeight(scale);
		float x = (float) Gfx.mouseX(scale) - grabX, y = (float) Gfx.mouseY(scale) - grabY;
		float units = Gfx.unitsPerGamePixel(sw);
		if (banner) preview.placeBanner(TwinlyConfig.get(), sw, sh, x, y, units);
		else NotificationLayout.place(TwinlyConfig.get(), sw, sh, x, y, preview.height(), units);
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		if (moving || dragging(scaleSlider)) return true;
		if (event.button() == InputConstants.MOUSE_BUTTON_LEFT && preview != null) {
			updateUnits();
			double px = Gfx.mouseX(ui), py = Gfx.mouseY(ui);
			if (px >= panelX && px < panelX + W && py >= panelY && py < panelY + H)
				return super.mouseClicked(event, doubleClick);
			float scale = overlayScale();
			double x = Gfx.mouseX(scale), y = Gfx.mouseY(scale);
			if (preview.contains(x, y)) {
				focus(null);
				grabX = (float) x - preview.x();
				grabY = (float) y - preview.y();
				moving = true;
				return true;
			}
		}
		return super.mouseClicked(event, doubleClick);
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		if (moving && event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
			move(overlayScale());
			moving = false;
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
