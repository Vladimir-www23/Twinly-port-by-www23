package dev.twinly.ui;

import dev.twinly.L10n;
import dev.twinly.TwinlyConfig;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import org.jspecify.annotations.Nullable;

import static dev.twinly.ui.PaletteEditorModal.t;

/** Every theme remains accessible here, including themes removed from the quick selector. */
final class PaletteListModal implements HubModal {
	private final HubScreen hub;
	private final PaletteEditorModal draft;
	private final TwinlyConfig config = TwinlyConfig.get();
	private final MenuPalettes themes = config.menuPalettes;
	private MenuPalettes.@Nullable Entry deleting;

	PaletteListModal(HubScreen hub, PaletteEditorModal draft) {
		this.hub = hub;
		this.draft = draft;
	}

	@Override public int width() { return 354; }
	@Override public int height() { return 222; }
	@Override public HubModal back() { return draft; }
	@Override public void opened() { hub.resetScroll("paletteLibrary"); }

	@Override
	public void draw(GuiGraphicsExtractor g, int x, int y, int w, int h) {
		hub.modalHeader(g, x, y, w, t("all"));
		int left = x + 12, top = y + 46, width = w - 24, height = h - 84;
		Gfx.textMid(g, t("select"), Gfx.R, 7, left + 4, y + 36, Theme.TEXT_DIM);
		Gfx.textRight(g, t("in_menu"), Gfx.S, 7, left + width - 5, y + 36, Theme.TEXT_DIM);
		int off = Math.round(hub.beginScroll(g, "paletteLibrary", left, top, width, height, themes.all().size() * 23));
		int row = top - off;
		var selected = themes.current(config);
		for (var entry : themes.all()) {
			if (row + 22 > top && row < top + height) drawRow(g, entry, selected == entry, left, row, width);
			row += 23;
		}
		hub.endScroll(g, "paletteLibrary", left, top, width, height, x + w - 8);
		int bottom = y + h - 30;
		hub.button(g, left, bottom, 126, 19, t("restore"), Icon.REFRESH, TwinlyScreen.Style.GHOST, true, () -> {
			themes.restoreStock();
			deleting = null;
			TwinlyConfig.save();
		});
		hub.button(g, left + width - 78, bottom, 78, 19, L10n.t("twinly.btn.back"), TwinlyScreen.Style.SECONDARY, hub::closeModal);
	}

	private void drawRow(GuiGraphicsExtractor g, MenuPalettes.Entry entry, boolean active, int x, int y, int w) {
		boolean over = hub.hovered(x, y, w, 21);
		int bg = over ? Theme.CONTROL_HOVER : active ? Theme.CONTROL : Theme.ROW;
		Gfx.panel(g, x, y, w, 21, 4, bg, active ? Theme.ACCENT_HI : Theme.ROW_BORDER);
		Gfx.circle(g, x + 11, y + 10.5f, 6, entry.accent());
		Gfx.circle(g, x + 14, y + 13.5f, 3, entry.highlight());
		String label = entry.label();
		if (entry == deleting) {
			Gfx.textMid(g, Gfx.ellipsize(L10n.t("twinly.palette.remove_named", label), Gfx.S, 8, w - 158), Gfx.S, 8, x + 23, y + 10, Theme.TEXT);
			hub.button(g, x + w - 132, y + 2, 60, 17, L10n.t("twinly.btn.cancel"), TwinlyScreen.Style.GHOST, () -> deleting = null);
			hub.button(g, x + w - 70, y + 2, 66, 17, t("delete"), TwinlyScreen.Style.DANGER, () -> {
				themes.remove(config, entry);
				deleting = null;
				TwinlyConfig.save();
			});
			return;
		}
		Gfx.textMid(g, Gfx.ellipsize(label, Gfx.S, 8, w - 148), Gfx.S, 8, x + 23, y + 10, Theme.TEXT);
		if (hub.hovered(x, y, w - 119, 21)) hub.tooltip(label);
		hub.hit(x, y, w - 119, 21, () -> {
			themes.select(config, entry);
			TwinlyConfig.save();
			hub.openModal(null);
		});
		if (!entry.builtin()) {
			hub.iconButton(g, x + w - 116, y + 2, 17, Icon.TRASH, Theme.TEXT_DIM, Theme.DANGER, t("delete"), () -> deleting = entry);
		}
		hub.button(g, x + w - 97, y + 2, 64, 17, entry.builtin() ? t("copy") : L10n.t("twinly.btn.edit"),
			TwinlyScreen.Style.SECONDARY, () -> hub.openModal(new PaletteEditorModal(hub, entry, !entry.builtin())));
		boolean visible = themes.visible(entry);
		hub.checkbox(g, "palette:" + entry.id(), x + w - 21, y + 5, visible);
		if (hub.hovered(x + w - 31, y, 31, 21)) hub.tooltip(t(visible ? "hide" : "show"));
		hub.hit(x + w - 31, y, 31, 21, () -> {
			themes.show(entry, !visible);
			deleting = null;
			TwinlyConfig.save();
		});
	}
}
