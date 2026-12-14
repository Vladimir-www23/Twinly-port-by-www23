package dev.twinly.ui;

import dev.twinly.L10n;
import dev.twinly.diagnostics.SwitchDiagnostics;
import java.util.Locale;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** Per-process opt-in. No disk access unless the user requests an export. */
final class HubDiagnosticsTab {
	static final int ICON = 0xEAD8; // Codicon debug
	private final HubScreen hub;
	private int contentHeight = 228;
	private boolean exporting, failed;
	private String filename;

	HubDiagnosticsTab(HubScreen hub) {
		this.hub = hub;
	}

	void draw(GuiGraphicsExtractor g, int x, int top, int w, int h) {
		float offset = hub.beginScroll(g, "diagnostics", x - 4, top, w + 8, h, contentHeight);
		int y = Math.round(top - offset), start = y;
		boolean on = SwitchDiagnostics.enabled();
		int n = SwitchDiagnostics.captureCount();
		int pending = SwitchDiagnostics.pendingCount();
		SwitchDiagnostics.Reading reading = SwitchDiagnostics.latest();

		Gfx.round(g, x, y, w, 26, 5, on ? Theme.ACCENT_SOFT : Theme.CONTROL);
		Gfx.circle(g, x + 11, y + 13, 2.5f, on ? Theme.OK : Theme.TEXT_DIM);
		Gfx.textMid(g, Gfx.ellipsize(t("record"), Gfx.S, 8, w - 56), Gfx.S, 8, x + 19, y + 13, Theme.TEXT);
		hub.toggleSwitch(g, "switchTrace", x + w - 30, y + 13, on);
		hub.hit(x, y, w, 26, () -> SwitchDiagnostics.setEnabled(!on));
		y += 38;
		y += paragraph(g, t("window"), x, y, w, Theme.TEXT_DIM);
		y += paragraph(g, t("signals"), x, y, w, Theme.TEXT_DIM);
		y += 7;
		Gfx.rect(g, x, y, w, 1f / Gfx.scale(), HubScreen.LINE);
		y += 14;
		Gfx.textMid(g, t("last"), Gfx.S, 8, x, y, Theme.TEXT);
		y += 16;
		if (pending > 0) y += paragraph(g, t("pending", pending), x, y, w, Theme.TEXT_DIM);
		if (n == 0) {
			y += paragraph(g, t(on ? "waiting" : "start"), x, y, w, Theme.TEXT_DIM);
		} else if (reading.pending()) {
			y += paragraph(g, t("partial"), x, y, w, Theme.WARN);
		} else {
			y += paragraph(g, t("result", reading.frames(), ms(reading.baselineNs()), ms(reading.peakNs())), x, y, w, Theme.TEXT);
			if (!reading.complete()) y += paragraph(g, t("partial"), x, y, w, Theme.WARN);
		}
		y += paragraph(g, t("correlation"), x, y, w, Theme.TEXT_DIM);
		y += 8;
		String save = t(exporting ? "saving" : "export"), clear = t("clear");
		int saveWidth = hub.buttonWidth(save);
		boolean ready = !exporting && n > 0;
		hub.button(g, x, y, saveWidth, 20, save, 0, TwinlyScreen.Style.PRIMARY, ready, this::export);
		hub.button(g, x + saveWidth + 6, y, hub.buttonWidth(clear, Icon.TRASH), 20, clear, Icon.TRASH,
			TwinlyScreen.Style.SECONDARY, ready, this::clear);
		y += 26;
		String manual = t("manual");
		hub.button(g, x, y, hub.buttonWidth(manual), 20, manual, 0, TwinlyScreen.Style.SECONDARY, on,
			() -> SwitchDiagnostics.trigger(SwitchDiagnostics.Kind.MANUAL, 0));
		y += 30;
		if (failed) y += paragraph(g, t("error"), x, y, w, Theme.WARN);
		if (filename != null) y += paragraph(g, t("saved", filename), x, y, w, Theme.OK);
		y += paragraph(g, t("privacy"), x, y, w, Theme.TEXT_DIM);
		contentHeight = y - start + 4;
		hub.endScroll(g, "diagnostics", x - 4, top, w + 8, h, x + w + 6);
	}

	private void export() {
		if (exporting) return;
		exporting = true;
		filename = null;
		failed = false;
		var mc = hub.mc();
		SwitchDiagnostics.exportAsync(mc.gameDirectory.toPath()).whenComplete((path, error) ->
			mc.execute(() -> {
				exporting = false;
				failed = error != null;
				if (error == null) filename = path.getFileName().toString();
			}));
	}

	private void clear() {
		SwitchDiagnostics.clear();
		failed = false;
		filename = null;
	}

	private static String ms(long ns) {
		return ns == 0 ? "-" : L10n.t("twinly.info.ms", String.format(Locale.ROOT, "%.2f", ns / 1_000_000.0));
	}

	private static int paragraph(GuiGraphicsExtractor g, String text, int x, int y, int width, int color) {
		return Gfx.paragraph(g, text, Gfx.R, 8, x, y, width, 11, 5, color) * 11 + 4;
	}

	private static String t(String key, Object... args) {
		return L10n.t("twinly.diag." + key, args);
	}
}
