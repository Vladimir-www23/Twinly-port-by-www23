package dev.twinly.ui;

import dev.twinly.L10n;
import dev.twinly.TwinlyConfig;
import dev.twinly.UiScale;
import dev.twinly.session.Session;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.ActiveTextCollector;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;
import org.jspecify.annotations.Nullable;

/** A session's decorated Minecraft messages, including styles on wrapped and bidirectional lines. */
final class StyledChatLog {
	private static final int LINE_H = 11;
	private record Row(Session.ChatLine line, FormattedCharSequence text) {}
	record Hit(Session.ChatLine line, Style style) {}

	private final HubScreen hub;
	private final List<Row> rows = new ArrayList<>();
	private Session.@Nullable ChatLine last;
	private int logSize, wrapWidth, height;
	private float scale;
	// Replay exactly the last rendered rows for a click. Parameters include the real
	// pose (even fractional scrolling or an opening animation) and viewport scissor.
	private ActiveTextCollector.@Nullable Parameters painted;
	private int first, end;
	private int screenWidth, screenHeight;
	private Session.@Nullable ChatLine highlight;
	private long highlightedUntil;
	private boolean jump;

	void nextMention(Session session) {
		highlight = session.nextMention();
		jump = highlight != null;
	}

	StyledChatLog(HubScreen hub) {
		this.hub = hub;
	}

	private float textScale() {
		var window = hub.mc().getWindow();
		float max = Math.clamp(Math.min(window.getWidth() / 480f, window.getHeight() / 260f), 1.25f, 4f);
		UiScale range = new UiScale(Math.max(1f, max * 0.35f), max);
		// The hub already applied its scale; choose the chat text size in physical pixels.
		return range.pixels(TwinlyConfig.get().chatScalePercent) / hub.ui;
	}

	void draw(GuiGraphicsExtractor g, Session session, int x, int y, int w, int h) {
		List<Session.ChatLine> log = session.chatLog();
		painted = null;
		if (w <= 0 || h <= 0) return;
		float nextScale = textScale();
		int available = Math.max(1, (int) (w / nextScale) - 1);
		Session.@Nullable ChatLine latest = log.isEmpty() ? null : log.getLast();
		boolean reflow = latest != last || log.size() != logSize || available != wrapWidth;
		if (reflow || height != h || nextScale != scale) {
			boolean pinned = hub.atScrollEnd("chat", rows.size() * LINE_H * scale, height);
			if (reflow) {
				// A busy server normally appends one message. Do not rewrap the entire
				// long history on every incoming line. Rebuild when a line was removed.
				boolean append = available == wrapWidth && logSize > 0 && log.size() > logSize && log.get(logSize - 1) == last;
				if (!append) rows.clear();
				for (int i = append ? logSize : 0; i < log.size(); i++) {
					Session.ChatLine line = log.get(i);
					for (var part : hub.mc().font.split(line.text(), available)) rows.add(new Row(line, part));
				}
				wrapWidth = available;
				last = latest;
				logSize = log.size();
			}
			height = h;
			scale = nextScale;
			if (pinned) hub.scrollToEnd("chat");
		}
		if (rows.isEmpty()) {
			Gfx.textCenter(g, L10n.t("twinly.chat.empty"), Gfx.R, 8, x + w / 2f, y + h / 2f, Theme.TEXT_DIM);
			return;
		}
		float pitch = LINE_H * scale;
		if (jump) {
			jump = false;
			for (int i = 0; i < rows.size(); i++) {
				if (rows.get(i).line() != highlight) continue;
				hub.scrollTo("chat", i * pitch - Math.max(0, (h - pitch) / 3));
				highlightedUntil = System.currentTimeMillis() + 1800;
				break;
			}
		}
		if (System.currentTimeMillis() > highlightedUntil) highlight = null;
		float off = hub.beginScroll(g, "chat", x, y, w, h, rows.size() * pitch);
		first = Math.max(0, (int) (off / pitch));
		end = Math.min(rows.size(), (int) Math.ceil((off + h + 1) / pitch));
		g.pose().pushMatrix();
		g.pose().translate(x, y - off);
		g.pose().scale(scale);
		var renderer = g.textRenderer(GuiGraphicsExtractor.HoveredTextEffects.TOOLTIP_AND_CURSOR);
		painted = renderer.defaultParameters();
		screenWidth = hub.width;
		screenHeight = hub.height;
		for (int i = first; i < end; i++) {
			Row row = rows.get(i);
			if (row.line() == highlight) {
				g.fill(0, i * LINE_H, available, (i + 1) * LINE_H, Theme.ACCENT_SOFT);
				session.viewedMention(row.line());
			}
			renderer.accept(0, i * LINE_H + 1, row.text());
		}
		g.pose().popMatrix();
		hub.endScroll(g, "chat", x, y, w, h, x + w + 6);
	}

	@Nullable Hit find(MouseButtonEvent event) {
		var frame = painted;
		if (frame == null || screenWidth != hub.width || screenHeight != hub.height || scale != textScale()) return null;
		int mx = (int) event.x(), my = (int) event.y();
		if (frame.scissor() == null || !frame.scissor().containsPoint(mx, my)) return null;
		var finder = new ActiveTextCollector.ClickableStyleFinder(hub.mc().font, mx, my)
			.includeInsertions(event.hasShiftDown());
		finder.defaultParameters(frame);
		for (int i = first; i < end; i++) {
			Row row = rows.get(i);
			finder.accept(0, i * LINE_H + 1, row.text());
			Style found = finder.result();
			if (found != null) return new Hit(row.line(), found);
		}
		return null;
	}
}
