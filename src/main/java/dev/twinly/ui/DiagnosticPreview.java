package dev.twinly.ui;

import static dev.twinly.ui.HubDiagnosticsTab.t;

import dev.twinly.L10n;
import dev.twinly.diagnostics.PcConsent;
import dev.twinly.diagnostics.SwitchDiagnostics;
import java.util.ArrayList;
import java.util.List;
import java.util.function.ObjLongConsumer;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** Frozen CSV, optional PC sidecar. Only the visible page is formatted, not the entire recording. */
final class DiagnosticPreview implements HubModal {
	private static final int PAGE = 64;
	private static final String SCROLL = "diagnostic-preview";
	private final HubScreen hub;
	private final SwitchDiagnostics.Report report;
	private final PcConsent consent;
	private final long ticket;
	private final ObjLongConsumer<SwitchDiagnostics.Report> save;
	private boolean include, showPc;
	private int page, cachedPage = -1, cachedWidth, cachedScale;
	private final List<String> csv = new ArrayList<>();

	DiagnosticPreview(HubScreen hub, SwitchDiagnostics.Report report, PcConsent consent,
				ObjLongConsumer<SwitchDiagnostics.Report> save) {
		this.hub = hub;
		this.report = report;
		this.consent = consent;
		this.save = save;
		ticket = consent.ticket();
		showPc = include = ticket != 0;
	}

	@Override public int width() { return 492; }
	@Override public int height() { return 372; }
	@Override public boolean fitHeight() { return true; }
	@Override public void opened() { hub.resetScroll(SCROLL); }

	@Override
	public void draw(GuiGraphicsExtractor g, int x, int y, int w, int h) {
		hub.modalHeader(g, x, y, w, t("preview"));
		int left = x + 14, inner = w - 28;
		Gfx.textMid(g, t("preview.counts", report.windows(), report.incomplete(), report.lineCount()),
			Gfx.R, 8, left, y + 38, report.incomplete() > 0 ? Theme.WARN : Theme.TEXT_DIM);
		var pc = consent.snapshot(ticket);
		if (pc == null) {
			include = showPc = false;
			Gfx.textMid(g, t("preview.csv"), Gfx.S, 8, left, y + 56, Theme.TEXT);
		} else {
			hub.checkbox(g, "includePc", left, y + 51, include);
			Gfx.textMid(g, t("preview.include"), Gfx.R, 8, left + 15, y + 56, Theme.TEXT);
			hub.hit(left, y + 47, inner, 18, () -> {
				showPc = include = !include;
				hub.resetScroll(SCROLL);
			});
		}
		if (include) {
			hub.segmented(g, left, y + 68, 18, new String[]{"CSV", ".pc.txt"}, showPc ? 1 : 0, p -> {
				showPc = p == 1;
				hub.resetScroll(SCROLL);
			});
		}
		if (!showPc) {
			int pages = (report.lineCount() + PAGE - 1) / PAGE;
			int right = left + inner;
			hub.button(g, right - 106, y + 68, 20, 18, "<", 0, TwinlyScreen.Style.SECONDARY, page > 0, () -> move(-1));
			Gfx.textCenter(g, (page + 1) + " / " + pages, Gfx.S, 7, right - 53, y + 77, Theme.TEXT);
			hub.button(g, right - 20, y + 68, 20, 18, ">", 0, TwinlyScreen.Style.SECONDARY, page + 1 < pages, () -> move(1));
		} else {
			Gfx.textRight(g, t("preview.unavailable"), Gfx.R, 7, left + inner, y + 77, Theme.TEXT_DIM);
		}

		// No PC cache in the dialog; revoking permission invalidates the ticket immediately.
		int top = y + 92, height = h - 136;
		List<String> lines = showPc && pc != null ? pc.lines() : csv(inner - 20);
		Gfx.round(g, left, top, inner, height, 4, Theme.FIELD);
		float offset = hub.beginScroll(g, SCROLL, left, top + 2, inner, height - 4, lines.size() * 11 + 8);
		int first = Math.max(0, (int) (offset / 11) - 1);
		for (int i = first; i < lines.size() && i <= first + height / 11 + 2; i++) {
			String line = lines.get(i);
			Gfx.textMid(g, line, Gfx.R, 7, left + 7, top + 11 + 11 * i - offset, line.startsWith("#") ? Theme.TEXT_DIM : Theme.TEXT);
		}
		hub.endScroll(g, SCROLL, left, top + 2, inner, height - 4);
		String cancel = L10n.t("twinly.btn.cancel"), confirm = t("preview.save");
		int by = y + h - 34, saveW = hub.buttonWidth(confirm);
		hub.button(g, left, by, hub.buttonWidth(cancel), 20, cancel, TwinlyScreen.Style.SECONDARY, hub::closeModal);
		hub.button(g, left + inner - saveW, by, saveW, 20, confirm, TwinlyScreen.Style.PRIMARY, () -> {
			if (!hub.isModal(this)) return;
			hub.closeModal();
			save.accept(report, include ? ticket : 0);
		});
	}

	private void move(int delta) {
		page = Math.clamp(page + delta, 0, (report.lineCount() - 1) / PAGE);
		hub.resetScroll(SCROLL);
	}

	private List<String> csv(int width) {
		if (page == cachedPage && width == cachedWidth && Gfx.scale() == cachedScale) return csv;
		csv.clear();
		cachedPage = page;
		cachedWidth = width;
		cachedScale = Gfx.scale();
		int start = page * PAGE, end = Math.min(report.lineCount(), start + PAGE);
		for (int i = start; i < end; i++) csv.addAll(Gfx.wrapChat(report.line(i), Gfx.R, 7, width));
		return csv;
	}
}
