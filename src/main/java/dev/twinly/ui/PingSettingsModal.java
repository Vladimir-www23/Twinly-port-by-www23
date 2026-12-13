package dev.twinly.ui;

import dev.twinly.L10n;
import dev.twinly.PingThresholds;
import dev.twinly.TwinlyConfig;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** A draft is isolated from the live HUD until all four ranges are valid and saved. */
final class PingSettingsModal implements HubModal {
	private final HubScreen hub;
	private final TwinlyScreen.TextField[] fields = new TwinlyScreen.TextField[4];

	PingSettingsModal(HubScreen hub) {
		this.hub = hub;
		for (int i = 0; i < fields.length; i++) {
			int next = (i + 1) % fields.length;
			var field = new TwinlyScreen.TextField(5, c -> c >= '0' && c <= '9');
			field.onTab = () -> hub.focus(fields[next]);
			field.onEnter = next == 0 ? this::save : field.onTab;
			fields[i] = field;
		}
		setDraft(TwinlyConfig.get().pingThresholds());
	}

	private void setDraft(int[] values) {
		for (int i = 0; i < fields.length; i++) fields[i].value = Integer.toString(values[i]);
	}

	private int[] draft() {
		int[] values = new int[fields.length];
		for (int i = 0; i < fields.length; i++) {
			String text = fields[i].value;
			values[i] = text.isEmpty() ? -1 : Integer.parseInt(text);
		}
		return values;
	}

	private void save() {
		int[] values = draft();
		if (!PingThresholds.valid(values)) return;
		TwinlyConfig.get().setPingThresholds(values);
		TwinlyConfig.save();
		hub.closeModal();
	}

	@Override
	public int width() {
		return 284;
	}

	@Override
	public int height() {
		return 218;
	}

	@Override
	public void draw(GuiGraphicsExtractor g, int x, int y, int w, int h) {
		hub.modalHeader(g, x, y, w, L10n.t("twinly.settings.hud_ranges"));
		Gfx.textMid(g, L10n.t("twinly.settings.hud_ranges_hint"), Gfx.R, 7, x + 16, y + 36, Theme.TEXT_DIM);
		int[] values = draft();
		int center = x + w / 2;
		for (int i = 0; i < 5; i++) {
			int cy = y + 57 + i * 23;
			int bars = 5 - i;
			Gfx.signalBars(g, x + 38, cy + 3, bars);
			Gfx.textMid(g, Integer.toString(bars), Gfx.S, 8, x + 47, cy, Theme.TEXT);
			if (i == 4) {
				String last = values[i - 1] < 0 ? "?" : fields[i - 1].value;
				Gfx.textMid(g, L10n.t("twinly.settings.hud_ranges_over", last), Gfx.R, 8, center - 12, cy, Theme.TEXT_DIM);
				continue;
			}
			int lo = i == 0 ? 0 : values[i - 1] < 0 ? -1 : values[i - 1] + 1;
			Gfx.textRight(g, (lo < 0 ? "?" : Integer.toString(lo)) + " –", Gfx.R, 8, center, cy, Theme.TEXT_DIM);
			hub.field(g, fields[i], center + 6, cy - 9, 62, 18, "");
			Gfx.textMid(g, L10n.t("twinly.settings.hud_ranges_ms"), Gfx.R, 8, center + 74, cy, Theme.TEXT_DIM);
		}
		boolean valid = PingThresholds.valid(values);
		if (!valid) Gfx.textMid(g, L10n.t("twinly.settings.hud_ranges_error"), Gfx.R, 7, x + 16, y + h - 48, Theme.DANGER);
		int by = y + h - 34;
		hub.button(g, x + 14, by, 68, 20, L10n.t("twinly.btn.reset"), TwinlyScreen.Style.GHOST,
			() -> setDraft(PingThresholds.defaults()));
		hub.button(g, x + w - 153, by, 66, 20, L10n.t("twinly.btn.cancel"), TwinlyScreen.Style.SECONDARY, hub::closeModal);
		hub.button(g, x + w - 80, by, 66, 20, L10n.t("twinly.btn.save"), 0, TwinlyScreen.Style.PRIMARY, valid, this::save);
	}
}
