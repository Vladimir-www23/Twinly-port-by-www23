package dev.twinly.ui;

import dev.twinly.TwinlyClient;
import dev.twinly.TwinlyConfig;
import dev.twinly.L10n;
import dev.twinly.session.Session;
import dev.twinly.session.LanWorld;
import dev.twinly.session.SessionManager;
import dev.twinly.TwinlyConfig.HudAlignment;
import org.jspecify.annotations.Nullable;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.util.ARGB;
import com.mojang.blaze3d.platform.InputConstants;

/**
 * In-game accounts widget (top-left), Twinly toasts (bottom-right) and the switch banner.
 * The account panel, regular notifications and account switch notice each use a separate scale.
 */
public final class Hud {
	// Animated rows must not hold on to disconnected worlds after the user clears the list.
	private static final Anim ANIM = new Anim(new java.util.WeakHashMap<>());
	private static final int MAX_ROWS = HudLayout.LIMIT;

	private Hud() {}

	// Render-thread counters only. Sampling is handled by the diagnostics recorder, not per frame here.
	private static int renderCalls;
	private static int lastRenderState;

	public static int renderCalls() { return renderCalls; }

	/**
	 * Last accounts widget result: 0 not called, 1 disabled, 2 hidden HUD, 3 full debug overlay,
	 * 4 Twinly screen or chat selector, 5 no active game, 6 submitted, 7 drawing did not complete.
	 */
	public static int lastRenderState() { return lastRenderState; }

	public static void render(GuiGraphicsExtractor g, DeltaTracker delta) {
		renderCalls++;
		Minecraft mc = Minecraft.getInstance();
		ANIM.frame();
		boolean hidden = mc.gui.hud.isHidden();
		// Pinned debug entries (for example FPS) make showDebugScreen() true even with F3 closed.
		boolean debugOpen = mc.debugEntries.isOverlayVisible();
		boolean overScreen = mc.gui.screen() instanceof TwinlyScreen || ChatTargetPanel.visible();
		if (!TwinlyConfig.get().hud) lastRenderState = 1;
		else if (hidden) lastRenderState = 2;
		else if (debugOpen) lastRenderState = 3;
		else if (overScreen) lastRenderState = 4;
		else if (mc.level == null || mc.player == null || SessionManager.active() == null || SessionManager.active().closed) lastRenderState = 5;
		else {
			lastRenderState = 7;
			// One measurement feeds scale, hit box and drawing, even when the font atlas changes.
			HudLayout layout = currentLayout(false);
			float hs = Gfx.hudScale(layout);
			int previous = Gfx.beginWidget(g, hs);
			try {
				int[] b = bounds(Gfx.uiWidth(hs), Gfx.uiHeight(hs), layout);
				renderWidget(g, b[0], b[1], false, layout);
			} finally {
				Gfx.endWidget(g, previous);
			}
			lastRenderState = 6;
		}
		float scale = Gfx.notificationScale();
		Gfx.begin(g, scale);
		try {
			int width = Gfx.uiWidth(scale);
			if (!hidden && !debugOpen && !overScreen) Notifications.render(g, width, Gfx.uiHeight(scale));
		} finally {
			Gfx.end(g);
		}
		Notifications.renderBanner(g);
	}

	private static final int MARGIN = 6;

	static HudLayout currentLayout(boolean preview) {
		int live = preview ? 2 : SessionManager.liveCount();
		boolean destinations = !preview && live > 1 && SessionLabel.hasDuplicates(SessionManager.sessions());
		TwinlyConfig c = TwinlyConfig.get();
		var fit = c.hudAlignment.fitsContent() ? measure(c, live, preview, destinations) : null;
		return HudLayout.of(c, live, preview, destinations, fit);
	}

	private static String sampleName(int index) {
		return index == 0 ? "twink1" : "twink2";
	}

	private static HudLayout.Fit measure(TwinlyConfig c, int live, boolean preview, boolean destinations) {
		float name = 0, subtitle = 0;
		boolean connecting = false;
		if (preview) {
			name = Math.max(Gfx.width(sampleName(0), Gfx.S, 7), Gfx.width(sampleName(1), Gfx.S, 7));
		} else {
			var sessions = SessionManager.sessions();
			int shown = 0;
			for (Session session : sessions) {
				if (session.closed) continue;
				// Reserve semibold even for parked sessions so a switch cannot nudge the panel.
				name = Math.max(name, Gfx.width(session.name(), Gfx.S, 7));
				if (destinations && SessionLabel.duplicate(session, sessions))
					subtitle = Math.max(subtitle, Gfx.width(SessionLabel.destination(session), Gfx.S, 7));
				connecting |= session.status() != Session.Status.ONLINE;
				if (++shown == MAX_ROWS) break;
			}
		}
		// Four digits cover normal ping fluctuations, without allocating a full extra column.
		float status = c.hudPing ? Math.min(38, Gfx.width(Gfx.pingLabel(8888), Gfx.R, 7) + 1)
			+ Gfx.SIGNAL_WIDTH + 3 : connecting ? 11 : 0;
		float minPanel = Gfx.width(L10n.t("twinly.hud.title"), Gfx.S, 7) + 50;
		if (HudLayout.hints(c, live))
			minPanel = Math.max(minPanel, Gfx.width(L10n.t("twinly.hud.hint", modifierLabel()), Gfx.R, 7) + 16);
		if (live > MAX_ROWS)
			minPanel = Math.max(minPanel, Gfx.width(L10n.t("twinly.hud.more", live - MAX_ROWS), Gfx.R, 7) + 16);
		return new HudLayout.Fit(name + 1, subtitle + 1, status, (int) Math.ceil(minPanel));
	}

	public static int[] size(boolean preview) {
		HudLayout layout = currentLayout(preview);
		return new int[] {layout.width(), layout.height()};
	}

	/** Widget rectangle {x, y, w, h} in HUD units for the saved position. */
	public static int[] bounds(int sw, int sh, boolean preview) {
		return bounds(sw, sh, currentLayout(preview));
	}

	static int[] bounds(int sw, int sh, HudLayout layout) {
		TwinlyConfig c = TwinlyConfig.get();
		int x = MARGIN + Math.round(c.hudX * Math.max(0, sw - layout.width() - MARGIN * 2));
		int bottom = OverlaySpace.bottom(sw, sh, x, layout.width(), Gfx.unitsPerGamePixel(sw));
		int y = MARGIN + Math.round(c.hudY * Math.max(0, bottom - layout.height() - MARGIN * 2));
		return new int[] {x, y, layout.width(), layout.height()};
	}

	/** Saves a position (top-left in HUD units) as fractions of the free space. */
	public static void place(int sw, int sh, float x, float y, boolean preview) {
		int[] sz = size(preview);
		TwinlyConfig c = TwinlyConfig.get();
		float fw = Math.max(1, sw - sz[0] - MARGIN * 2);
		c.hudX = Math.max(0, Math.min(1, (x - MARGIN) / fw));
		int left = MARGIN + Math.round(c.hudX * Math.max(0, sw - sz[0] - MARGIN * 2));
		int bottom = OverlaySpace.bottom(sw, sh, left, sz[0], Gfx.unitsPerGamePixel(sw));
		float fh = Math.max(1, bottom - sz[1] - MARGIN * 2);
		c.hudY = Math.max(0, Math.min(1, (y - MARGIN) / fh));
	}

	/** Toasts over Twinly screens and over menus (where the in-game HUD is not drawn). */
	public static void renderOverScreen(GuiGraphicsExtractor g) {
		float hs = Gfx.notificationScale();
		Gfx.begin(g, hs);
		try {
			Notifications.render(g, Gfx.uiWidth(hs), Gfx.uiHeight(hs));
		} finally {
			Gfx.end(g);
		}
	}

	public static String keyName(KeyMapping key) {
		String name = key.getTranslatedKeyMessage().getString();
		if (key.isUnbound()) return "-";
		if ("`".equals(name) || key.saveString().endsWith("grave.accent")) {
			String lang = Minecraft.getInstance().getLanguageManager().getSelected();
			if (lang != null && (lang.startsWith("ru_") || lang.startsWith("be_") || lang.startsWith("uk_"))) return "Ё";
		}
		return name;
	}

	/** The editor always shows exactly two examples, independently of the active accounts. */
	public static void renderWidget(GuiGraphicsExtractor g, int x, int y, boolean preview) {
		renderWidget(g, x, y, preview, currentLayout(preview));
	}

	static void renderWidget(GuiGraphicsExtractor g, int x, int y, boolean preview, HudLayout layout) {
		int width = layout.width();
		Gfx.panel(g, x, y, width, layout.height(), 5, Theme.PANEL, Theme.PANEL_BORDER);
		float hy = y + 9.5f;
		String title = L10n.t("twinly.hud.title");
		Gfx.textMid(g, title, Gfx.S, 7, x + 8, hy, Theme.TEXT);
		Gfx.textMid(g, String.valueOf(layout.count()), Gfx.S, 7, x + 10 + Gfx.width(title, Gfx.S, 7), hy, Theme.TEXT_MUTED);
		String key = Gfx.ellipsize(keyName(TwinlyClient.hubKey()), Gfx.S, 7,
			width - Gfx.width(title, Gfx.S, 7) - 43);
		float kw = Math.max(10, Gfx.width(key, Gfx.S, 7) + 6);
		Gfx.round(g, x + width - 7 - kw, hy - 5, kw, 10, 2.5f, 0x1CFFFFFF);
		Gfx.textCenter(g, key, Gfx.S, 7, x + width - 7 - kw / 2f, hy, Theme.TEXT_DIM);
		Gfx.rect(g, x + 1, y + 18, width - 2, 1f / Gfx.scale(), 0x10FFFFFF);

		if (preview) {
			for (int i = 0; i < layout.slots(); i++) drawCell(g, layout, x, y, i, null);
		} else {
			int slot = 0;
			for (Session session : SessionManager.sessions()) {
				if (slot >= layout.slots()) break;
				if (!session.closed) drawCell(g, layout, x, y, slot++, session);
			}
		}
		renderFooter(g, x, y + HudLayout.HEADER + layout.entriesHeight(), width, layout.count());
	}

	private static void drawCell(GuiGraphicsExtractor g, HudLayout layout, int x, int y, int index, @Nullable Session session) {
		int left = x + layout.columnX(index), top = y + layout.rowY(index);
		int w = layout.widthAt(index), h = layout.cellHeight();
		boolean active = session == null ? index == 0 : session.isActive();
		float t = session == null ? (active ? 1f : 0f) : ANIM.to(session, active);
		if (layout.gap() != 0) {
			int card = ARGB.srgbLerp(0.45f, Theme.CONTROL, Theme.ACCENT);
			Gfx.panel(g, left, top, w, h, 4, ARGB.srgbLerp(t, Theme.CONTROL, card), ARGB.multiplyAlpha(Theme.ACCENT_HI, t));
		} else if (t > 0.01f) {
			Gfx.rect(g, left + 1, top, w - 2, h, ARGB.multiplyAlpha(Theme.ACCENT_SOFT, t * 1.3f));
			Gfx.rect(g, layout.alignment().mirrored() ? left + w - 2.5f : left + 1, top + 2, 1.5f, h - 4, ARGB.multiplyAlpha(Theme.ACCENT_HI, t));
		}

		String nick = session == null ? sampleName(index) : session.name();
		boolean online = session == null || session.status() == Session.Status.ONLINE;
		boolean showPing = TwinlyConfig.get().hudPing;
		boolean mark = session != null && session.unreadChat > 0;
		int text = active ? Theme.TEXT : Theme.TEXT_DIM;
		Gfx.Face face = active ? Gfx.S : Gfx.R;
		boolean right = layout.alignment().mirrored();
		boolean centered = layout.alignment() == HudAlignment.CENTER;
		boolean stacked = layout.stacked();
		HudMetrics.Lines metrics = HudMetrics.lines(session, index);
		int primaryHeight = metrics.secondary().isEmpty() ? h : h - HudMetrics.SECOND_LINE;
		boolean destination = layout.destinations() && session != null && SessionLabel.duplicate(session, SessionManager.sessions());
		float row = top + (primaryHeight - (destination ? HudRow.SUBTITLE : 0)) / 2f;
		float nameY = stacked ? row - 5 : row;
		float infoY = stacked ? top + primaryHeight - 7 : row;

		int ping = !online || !showPing ? -1 : session == null ? (index == 0 ? 32 : 124)
			: LanWorld.isHost(session) ? -1 : session.ping();
		String pingText = online && showPing ? Gfx.ellipsize(Gfx.pingLabel(ping), Gfx.R, 7, 38) : "";
		float pingWidth = !online ? 11 : !showPing ? 0 : Gfx.width(pingText, Gfx.R, 7) + Gfx.SIGNAL_WIDTH + 3;
		String extras = metrics.primary();
		if (!extras.isEmpty()) {
			float capacity = w - (stacked ? 20 : 78) - pingWidth;
			if (layout.alignment().fitsContent()) capacity = Math.max(capacity, HudMetrics.width(TwinlyConfig.get(), false));
			extras = Gfx.ellipsize(extras, Gfx.R, 7, capacity);
		}
		float extraWidth = extras.isEmpty() ? 0 : Gfx.width(extras, Gfx.R, 7);
		float maxName = HudRow.nameLimit(layout.alignment(), w, stacked, mark, HudRow.infoWidth(pingWidth, extraWidth));
		String name = Gfx.ellipsize(nick, face, 7, maxName);
		float nameWidth = Gfx.width(name, face, 7);
		HudRow at = HudRow.of(layout.alignment(), w, stacked, nameWidth, mark, pingWidth, extraWidth);

		if (online && showPing) {
			float x0 = left + at.status();
			float textX = right ? x0 + Gfx.SIGNAL_WIDTH + 3 : x0;
			Gfx.textMid(g, pingText, Gfx.R, 7, textX, infoY, ping >= 0 ? Theme.TEXT_DIM : Theme.TEXT_MUTED);
			Gfx.pingBars(g, x0 + (right ? Gfx.SIGNAL_WIDTH : pingWidth), infoY + 3.5f, ping);
		} else if (!online) {
			Gfx.dots(g, left + at.status(), infoY, Theme.WARN);
		}
		if (!extras.isEmpty()) Gfx.textMid(g, extras, Gfx.R, 7, left + at.metrics(), infoY, Theme.TEXT_DIM);
		if (!metrics.secondary().isEmpty()) {
			String extraRow = Gfx.ellipsize(metrics.secondary(), Gfx.R, 7, w - 14);
			float extraY = top + h - 7;
			if (centered) Gfx.textCenter(g, extraRow, Gfx.R, 7, left + w / 2f, extraY, Theme.TEXT_DIM);
			else if (layout.alignment() == HudAlignment.LEFT || layout.alignment() == HudAlignment.JUSTIFIED_LEFT)
				Gfx.textMid(g, extraRow, Gfx.R, 7, left + 7, extraY, Theme.TEXT_DIM);
			else Gfx.textRight(g, extraRow, Gfx.R, 7, left + w - 7, extraY, Theme.TEXT_DIM);
		}

		Gfx.textMid(g, name, face, 7, left + at.name(), nameY, text);
		if (destination) {
			String server = SessionLabel.fit(SessionLabel.destination(session), w - 35);
			float subY = nameY + HudRow.SUBTITLE;
			// Without a data column a justified nickname moves to the opposite edge.
			boolean nameAtEnd = layout.alignment().justified() && pingWidth + extraWidth == 0;
			if (centered) Gfx.textCenter(g, server, Gfx.S, 7, left + w / 2f, subY, SessionLabel.color());
			else if (right != nameAtEnd)
				Gfx.textRight(g, server, Gfx.S, 7, left + at.name() + nameWidth, subY, SessionLabel.color());
			else Gfx.textMid(g, server, Gfx.S, 7, left + at.name(), subY, SessionLabel.color());
		}
		float fx = left + at.face();
		Gfx.textCenter(g, String.valueOf(index + 1), Gfx.S, 7, left + at.number(), nameY, active ? Theme.ACCENT_HI : Theme.TEXT_DIM);
		if (session == null) {
			Gfx.round(g, fx, nameY - 4, 8, 8, 2, Theme.CONTROL_HOVER);
			Gfx.icon(g, Icon.ACCOUNT, 8, fx + 4, nameY, active ? Theme.ACCENT_HI : Theme.TEXT_DIM);
		} else {
			Faces.draw(g, Faces.skin(session), Math.round(fx), Math.round(nameY) - 4, 8);
			if (mark) Gfx.circle(g, left + at.mark(), nameY, 2, Theme.ACCENT_HI);
			// Pending screens are independent of unread mentions; they never add a dot.
			if (!active && session.pendingScreen() != null)
				Gfx.icon(g, Icon.WARNING, 8, fx + (right ? 1 : 7), nameY + 3, Theme.WARN);
		}
	}

	private static void renderFooter(GuiGraphicsExtractor g, int x, int ry, int width, int live) {
		if (live > MAX_ROWS) {
			Gfx.textMid(g, L10n.t("twinly.hud.more", live - MAX_ROWS), Gfx.R, 7, x + 8, ry + 4, Theme.TEXT_MUTED);
			ry += 11;
		}
		if (HudLayout.hints(TwinlyConfig.get(), live)) {
			Gfx.rect(g, x + 1, ry + 1, width - 2, 1f / Gfx.scale(), 0x10FFFFFF);
			String hint = Gfx.ellipsize(L10n.t("twinly.hud.hint", modifierLabel()), Gfx.R, 7, width - 16);
			Gfx.textMid(g, hint, Gfx.R, 7, x + 8, ry + 8, Theme.TEXT_MUTED);
		}
	}

	public static String modifierLabel() {
		return switch (TwinlyConfig.get().switchModifier) {
			case "CTRL" -> "Ctrl";
			case "SHIFT" -> "Shift";
			case "OFF" -> "";
			default -> "Alt";
		};
	}

	/** Slot (0-based) for modifier+1..9 (modifier from the settings, no others held), else -1. */
	public static int altDigit(int key, int modifiers) {
		int need = switch (TwinlyConfig.get().switchModifier) {
			case "CTRL" -> InputConstants.MOD_CONTROL;
			case "SHIFT" -> InputConstants.MOD_SHIFT;
			case "OFF" -> 0;
			default -> InputConstants.MOD_ALT;
		};
		if (need == 0) return -1;
		int all = InputConstants.MOD_ALT | InputConstants.MOD_CONTROL | InputConstants.MOD_SHIFT | InputConstants.MOD_SUPER;
		if ((modifiers & need) == 0 || (modifiers & (all & ~need)) != 0) return -1;
		if (key >= InputConstants.KEY_1 && key <= InputConstants.KEY_9) return key - InputConstants.KEY_1;
		if (key >= InputConstants.KEY_NUMPAD1 && key <= InputConstants.KEY_NUMPAD9) return key - InputConstants.KEY_NUMPAD1;
		return -1;
	}
}
