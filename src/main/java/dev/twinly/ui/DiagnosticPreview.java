package dev.twinly.ui;

import static dev.twinly.ui.HubDiagnosticsTab.t;

import dev.twinly.L10n;
import dev.twinly.diagnostics.PcConsent;
import dev.twinly.diagnostics.PcSnapshot;
import dev.twinly.diagnostics.SwitchDiagnostics;
import java.util.ArrayList;
import java.util.List;
import java.util.function.ObjLongConsumer;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** One frozen CSV. Only the current page is formatted. The PC selection can be removed before saving. */
final class DiagnosticPreview implements HubModal {
	private static final int PAGE = 64;
	private static final String SCROLL = "diagnostic-preview";
	private final HubScreen hub;
	private final SwitchDiagnostics.Report report;
	private final PcConsent consent;
	private final long ticket;
	private final ObjLongConsumer<SwitchDiagnostics.Report> save;
	private boolean include;
	private int page, cachedPage = -1, cachedWidth, cachedScale;
	private final List<String> csv = new ArrayList<>();

	DiagnosticPreview(HubScreen hub, SwitchDiagnostics.Report report, PcConsent consent,
				ObjLongConsumer<SwitchDiagnostics.Report> save) {
		this.hub = hub;
		this.report = report;
		this.consent = consent;
		this.save = save;
		ticket = consent.ticket();
		include = ticket != 0;
	}

	@Override public int width() { return 492; }
	@Override public int height() { return 372; }
	@Override public boolean fitHeight() { return true; }
	@Override public void opened() { hub.resetScroll(SCROLL); }
	@Override public void closed() { csv.clear(); cachedPage = -1; }

	@Override
	public void draw(GuiGraphicsExtractor g, int x, int y, int w, int h) {
		hub.modalHeader(g, x, y, w, t("preview"));
		int left = x + 14, inner = w - 28, right = left + inner;
		var allowed = consent.snapshot(ticket);
		if (include && allowed == null) select(false);
		var chosen = include ? allowed : null;
		int count = report.lineCount(chosen);
		Gfx.textMid(g, t("preview.counts", report.windows(), report.incomplete(), count),
			Gfx.R, 8, left, y + 38, report.incomplete() > 0 ? Theme.WARN : Theme.TEXT_DIM);
		if (allowed == null) {
			Gfx.textMid(g, t("preview.csv"), Gfx.S, 8, left, y + 56, Theme.TEXT);
		} else {
			hub.checkbox(g, "includePc", left, y + 51, include);
			Gfx.textMid(g, t("preview.include"), Gfx.R, 8, left + 15, y + 56, Theme.TEXT);
			hub.hit(left, y + 47, inner, 18, () -> select(!include));
		}
		if (include) Gfx.textMid(g, t("preview.unavailable"), Gfx.R, 7, left, y + 77, Theme.TEXT_DIM);
		int pages = (count + PAGE - 1) / PAGE;
		hub.button(g, right - 106, y + 68, 20, 18, "<", 0, TwinlyScreen.Style.SECONDARY, page > 0, () -> move(-1, pages));
		Gfx.textCenter(g, (page + 1) + " / " + pages, Gfx.S, 7, right - 53, y + 77, Theme.TEXT);
		hub.button(g, right - 20, y + 68, 20, 18, ">", 0, TwinlyScreen.Style.SECONDARY, page + 1 < pages, () -> move(1, pages));

		int top = y + 92, height = h - 136;
		List<String> lines = csv(inner - 20, chosen);
		Gfx.round(g, left, top, inner, height, 4, Theme.FIELD);
		float offset = hub.beginScroll(g, SCROLL, left, top + 2, inner, height - 4, lines.size() * 11 + 8);
		int first = Math.max(0, (int) (offset / 11) - 1);
		for (int i = first; i < lines.size() && i <= first + height / 11 + 2; i++) {
			String line = lines.get(i);
			boolean dim = line.startsWith("#") && !line.startsWith("# pc.") && !line.startsWith("# [");
			Gfx.textMid(g, line, Gfx.R, 7, left + 7, top + 11 + 11 * i - offset, dim ? Theme.TEXT_DIM : Theme.TEXT);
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

	private void select(boolean checked) {
		include = checked;
		csv.clear();
		cachedPage = -1;
		page = 0;
		hub.resetScroll(SCROLL);
	}

	private void move(int delta, int pages) {
		page = Math.clamp(page + delta, 0, pages - 1);
		hub.resetScroll(SCROLL);
	}

	private List<String> csv(int width, PcSnapshot pc) {
		if (page == cachedPage && width == cachedWidth && Gfx.scale() == cachedScale) return csv;
		csv.clear();
		cachedPage = page;
		cachedWidth = width;
		cachedScale = Gfx.scale();
		int start = page * PAGE, end = Math.min(report.lineCount(pc), start + PAGE);
		for (int i = start; i < end; i++) csv.addAll(Gfx.wrapChat(report.line(i, pc), Gfx.R, 7, width));
		return csv;
	}
}
