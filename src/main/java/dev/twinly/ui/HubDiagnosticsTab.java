package dev.twinly.ui;

import dev.twinly.L10n;
import dev.twinly.diagnostics.PcConsent;
import dev.twinly.diagnostics.PcSnapshot;
import dev.twinly.diagnostics.SwitchDiagnostics;
import java.net.URI;
import java.util.Locale;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;

/** Two independent process-only opt-ins. Neither writes anything without Preview → Save. */
final class HubDiagnosticsTab {
	static final int ICON = 0xEAD8;
	static final URI ISSUES = URI.create("https://github.com/Vladimir-www23/Twinly-port-by-www23/issues");
	private static final PcConsent PC = new PcConsent();
	private static final PcSnapshot.Field[] FIELDS = PcSnapshot.Field.values();

	private final HubScreen hub;
	private final int[] contentHeight = {280, 440};
	private int page;
	private boolean exporting, failed;
	private PcConsent.Saved saved;

	HubDiagnosticsTab(HubScreen hub) {
		this.hub = hub;
	}

	void draw(GuiGraphicsExtractor g, int x, int top, int w, int h, int right, int header) {
		hub.action(g, right, header, t("issues"), Icon.LINK, TwinlyScreen.Style.SECONDARY,
			() -> hub.openModal(new Issues()));
		hub.segmented(g, x, top, 20, new String[]{t("events"), t("pc")}, page, p -> page = p);
		top += 27;
		h -= 27;
		String key = page == 0 ? "diagnostics" : "diagnostics-pc";
		float offset = hub.beginScroll(g, key, x - 4, top, w + 8, h, contentHeight[page]);
		int y = Math.round(top - offset);
		int end = page == 0 ? events(g, x, y, w) : computer(g, x, y, w);
		contentHeight[page] = end - y + 5;
		hub.endScroll(g, key, x - 4, top, w + 8, h, x + w + 6);
	}

	private int events(GuiGraphicsExtractor g, int x, int y, int w) {
		boolean on = SwitchDiagnostics.enabled();
		int n = SwitchDiagnostics.captureCount();
		int pending = SwitchDiagnostics.pendingCount();
		SwitchDiagnostics.Reading reading = SwitchDiagnostics.latest();
		y += toggle(g, x, y, w, "switchTrace", t("record"), on, () -> SwitchDiagnostics.setEnabled(!on));
		String manual = t("manual"), export = t(exporting ? "saving" : "export"), clear = t("clear");
		int manualW = hub.buttonWidth(manual), saveW = hub.buttonWidth(export), clearW = hub.buttonWidth(clear, Icon.TRASH);
		hub.button(g, x, y, manualW, 20, manual, 0, TwinlyScreen.Style.SECONDARY, on,
			() -> SwitchDiagnostics.trigger(SwitchDiagnostics.Kind.MANUAL, 0));
		int bx = x + manualW + 6;
		if (bx + saveW + 6 + clearW > x + w) {
			bx = x;
			y += 25;
		}
		hub.button(g, bx, y, saveW, 20, export, 0, TwinlyScreen.Style.PRIMARY, !exporting && n > 0, this::preview);
		hub.button(g, bx + saveW + 6, y, clearW, 20, clear, Icon.TRASH, TwinlyScreen.Style.SECONDARY,
			!exporting && n > 0, this::clear);
		y += 32;
		if (failed) y += paragraph(g, t("error"), x, y, w, Theme.WARN);
		if (saved != null) {
			y += paragraph(g, t("saved", saved.csv().getFileName().toString()), x, y, w, Theme.OK);
			if (saved.pc() != null) y += paragraph(g, t("saved", saved.pc().getFileName().toString()), x, y, w, Theme.OK);
			if (saved.pcFailed()) y += paragraph(g, t("pc.save_failure"), x, y, w, Theme.WARN);
		}
		Gfx.textMid(g, t("last"), Gfx.S, 8, x, y, Theme.TEXT);
		y += 15;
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
		y += 4;
		Gfx.rect(g, x, y, w, 1f / Gfx.scale(), HubScreen.LINE);
		y += 13;
		y += paragraph(g, t("window"), x, y, w, Theme.TEXT_DIM);
		y += paragraph(g, t("signals"), x, y, w, Theme.TEXT_DIM);
		y += paragraph(g, t("privacy"), x, y, w, Theme.TEXT_DIM);
		return y;
	}

	private int computer(GuiGraphicsExtractor g, int x, int y, int w) {
		var status = PC.status();
		boolean on = status != PcConsent.Status.OFF;
		y += toggle(g, x, y, w, "pcReport", t("pc.enable"), on, () -> {
			if (on) PC.revoke();
			else PC.enable(() -> PcSnapshot.game(hub.mc()));
		});
		y += 4;
		if (saved != null && saved.pcFailed()) y += paragraph(g, t("pc.save_failure"), x, y, w, Theme.WARN);
		y += paragraph(g, t("pc.local"), x, y, w, Theme.TEXT_DIM);
		y += paragraph(g, t("pc.scope"), x, y, w, Theme.TEXT_DIM);
		y += paragraph(g, t("pc." + status.name().toLowerCase(Locale.ROOT)), x, y, w,
			status == PcConsent.Status.FAILED ? Theme.WARN : Theme.TEXT);
		var values = PC.snapshot(PC.ticket());
		for (PcSnapshot.Field field : FIELDS) {
			String section = switch (field) {
				case CPU_MODEL -> "processor";
				case GPU_MODEL -> "graphics";
				case OS -> "system";
				case MINECRAFT -> "game";
				default -> null;
			};
			if (section != null) {
				y += 7;
				Gfx.textMid(g, t("pc.group." + section), Gfx.S, 8, x, y, Theme.TEXT);
				y += 14;
			}
			String label = t("pc.field." + field.key());
			Gfx.textMid(g, label, Gfx.R, 8, x, y, Theme.TEXT_DIM);
			if (values != null) {
				String value = switch (values.value(field)) {
					case PcSnapshot.UNKNOWN -> t("pc.unavailable");
					case "unlimited" -> t("pc.unlimited");
					case "true" -> t("pc.yes");
					case "false" -> t("pc.no");
					default -> values.value(field);
				};
				if (Gfx.width(value, Gfx.S, 8) + Gfx.width(label, Gfx.R, 8) + 8 > w) y += 12;
				Gfx.textRight(g, value, Gfx.S, 8, x + w, y, Theme.TEXT);
			}
			y += 13;
		}
		return y;
	}

	private int toggle(GuiGraphicsExtractor g, int x, int y, int w, String key, String label, boolean on, Runnable click) {
		var lines = Gfx.wrap(label, Gfx.S, 8, w - 54, 3);
		int h = 26 + (lines.size() - 1) * 11;
		Gfx.round(g, x, y, w, h, 5, on ? Theme.ACCENT_SOFT : Theme.CONTROL);
		Gfx.circle(g, x + 11, y + h / 2f, 2.5f, on ? Theme.OK : Theme.TEXT_DIM);
		for (int i = 0; i < lines.size(); i++) Gfx.textMid(g, lines.get(i), Gfx.S, 8, x + 19, y + 13 + i * 11, Theme.TEXT);
		hub.toggleSwitch(g, key, x + w - 30, y + h / 2f, on);
		hub.hit(x, y, w, h, click);
		return h + 8;
	}

	private void preview() {
		if (exporting) return;
		var report = SwitchDiagnostics.preview();
		if (report != null) hub.openModal(new DiagnosticPreview(hub, report, PC, this::save));
	}

	private void save(SwitchDiagnostics.Report report, long ticket) {
		if (exporting) return;
		exporting = true;
		saved = null;
		failed = false;
		var mc = hub.mc();
		PC.saveAsync(report, mc.gameDirectory.toPath(), ticket).whenComplete((result, error) ->
			mc.execute(() -> {
				exporting = false;
				failed = error != null;
				saved = result;
			}));
	}

	private void clear() {
		SwitchDiagnostics.clear();
		PC.revoke();
		failed = false;
		saved = null;
	}

	private static String ms(long ns) {
		return ns <= 0 ? t("na") : L10n.t("twinly.info.ms", String.format(Locale.ROOT, "%.2f", ns / 1_000_000.0));
	}

	private static int paragraph(GuiGraphicsExtractor g, String text, int x, int y, int width, int color) {
		return Gfx.paragraph(g, text, Gfx.R, 8, x, y, width, 11, 10, color) * 11 + 4;
	}

	static String t(String key, Object... args) {
		return L10n.t("twinly.diag." + key, args);
	}

	/** The only external action: explicit choice, then the game's standard confirmation. */
	private final class Issues implements HubModal {
		@Override public int width() { return 390; }
		@Override public int height() { return 218; }

		@Override
		public void draw(GuiGraphicsExtractor g, int x, int y, int w, int h) {
			hub.modalHeader(g, x, y, w, t("issues"));
			int left = x + 16, inner = w - 32, top = y + 40;
			top += paragraph(g, t("issues.public"), left, top, inner, Theme.WARN);
			top += paragraph(g, t("issues.steps"), left, top, inner, Theme.TEXT);
			top += paragraph(g, t("issues.attach"), left, top, inner, Theme.TEXT_DIM);
			paragraph(g, t("issues.private"), left, top, inner, Theme.TEXT_DIM);
			String open = t("issues.open"), cancel = L10n.t("twinly.btn.cancel");
			int by = y + h - 34;
			hub.button(g, left, by, hub.buttonWidth(cancel), 20, cancel, TwinlyScreen.Style.SECONDARY, hub::closeModal);
			int bw = hub.buttonWidth(open, Icon.LINK);
			hub.button(g, x + w - 16 - bw, by, bw, 20, open, Icon.LINK, TwinlyScreen.Style.PRIMARY, true, () -> {
				if (!hub.isModal(this)) return;
				hub.closeModal();
				ConfirmLinkScreen.confirmLinkNow(hub, ISSUES, false);
			});
		}
	}
}
