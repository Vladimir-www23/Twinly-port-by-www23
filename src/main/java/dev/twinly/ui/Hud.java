package dev.twinly.ui;

import dev.twinly.TwinlyClient;
import dev.twinly.TwinlyConfig;
import dev.twinly.L10n;
import dev.twinly.session.Session;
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
 * The account panel uses its saved scale; notifications follow the Minecraft GUI scale.
 */
public final class Hud {
	private static final Anim ANIM = new Anim();
	private static final int MAX_ROWS = HudLayout.LIMIT;

	private Hud() {}

	// Render-thread counters only. Sampling is handled by the diagnostics recorder, not per frame here.
	private static int renderCalls;
	private static int lastRenderState;

	public static int renderCalls() { return renderCalls; }

	/**
	 * Last accounts widget result: 0 not called, 1 disabled, 2 hidden HUD, 3 full debug overlay,
	 * 4 Twinly screen, 5 fewer than two sessions, 6 submitted, 7 drawing did not complete.
	 */
	public static int lastRenderState() { return lastRenderState; }

	public static void render(GuiGraphicsExtractor g, DeltaTracker delta) {
		renderCalls++;
		Minecraft mc = Minecraft.getInstance();
		ANIM.frame();
		boolean hidden = mc.gui.hud.isHidden();
		// Pinned debug entries (for example FPS) make showDebugScreen() true even with F3 closed.
		boolean debugOpen = mc.debugEntries.isOverlayVisible();
		boolean overScreen = mc.gui.screen() instanceof TwinlyScreen;
		if (!TwinlyConfig.get().hud) lastRenderState = 1;
		else if (hidden) lastRenderState = 2;
		else if (debugOpen) lastRenderState = 3;
		else if (overScreen) lastRenderState = 4;
		else if (SessionManager.liveCount() < 2) lastRenderState = 5;
		else {
			lastRenderState = 7;
			float hs = Gfx.hudScale(false);
			int previous = Gfx.beginWidget(g, hs);
			try {
				int[] b = bounds(Gfx.uiWidth(hs), Gfx.uiHeight(hs), false);
				renderWidget(g, b[0], b[1], false);
			} finally {
				Gfx.endWidget(g, previous);
			}
			lastRenderState = 6;
		}
		float scale = Gfx.notificationScale();
		Gfx.begin(g, scale);
		try {
			int width = Gfx.uiWidth(scale);
			if (!hidden && !mc.getDebugOverlay().showDebugScreen() && !overScreen) Notifications.render(g, width, Gfx.uiHeight(scale));
			Notifications.renderBanner(g, width);
		} finally {
			Gfx.end(g);
		}
	}

	private static final int MARGIN = 6;

	private static HudLayout layout(boolean preview) {
		return HudLayout.of(TwinlyConfig.get(), preview ? 2 : SessionManager.liveCount(), preview);
	}

	public static int[] size(boolean preview) {
		HudLayout layout = layout(preview);
		return new int[] {layout.width(), layout.height()};
	}

	/** Widget rectangle {x, y, w, h} in HUD units for the saved position. */
	public static int[] bounds(int sw, int sh, boolean preview) {
		int[] sz = size(preview);
		TwinlyConfig c = TwinlyConfig.get();
		int x = MARGIN + Math.round(c.hudX * Math.max(0, sw - sz[0] - MARGIN * 2));
		int y = MARGIN + Math.round(c.hudY * Math.max(0, sh - sz[1] - MARGIN * 2));
		return new int[] {x, y, sz[0], sz[1]};
	}

	/** Saves a position (top-left in HUD units) as fractions of the free space. */
	public static void place(int sw, int sh, float x, float y, boolean preview) {
		int[] sz = size(preview);
		TwinlyConfig c = TwinlyConfig.get();
		float fw = Math.max(1, sw - sz[0] - MARGIN * 2), fh = Math.max(1, sh - sz[1] - MARGIN * 2);
		c.hudX = Math.max(0, Math.min(1, (x - MARGIN) / fw));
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
		HudLayout layout = layout(preview);
		int width = layout.width();
		Gfx.panel(g, x, y, width, layout.height(), 5, Theme.PANEL, Theme.PANEL_BORDER);
		float hy = y + 9.5f;
		String title = L10n.t("twinly.hud.title");
		Gfx.textMid(g, title, Gfx.S, 7, x + 8, hy, Theme.TEXT);
		Gfx.textMid(g, String.valueOf(layout.count()), Gfx.S, 7, x + 10 + Gfx.width(title, Gfx.S, 7), hy, Theme.TEXT_MUTED);
		String key = keyName(TwinlyClient.hubKey());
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
			Gfx.rect(g, left + 1, top + 2, 1.5f, h - 4, ARGB.multiplyAlpha(Theme.ACCENT_HI, t));
		}

		String nick = session == null ? (index == 0 ? "twink1" : "twink2") : session.name();
		boolean online = session == null || session.status() == Session.Status.ONLINE;
		int ping = session == null ? (index == 0 ? 32 : 124) : online ? session.ping() : -1;
		boolean mark = session != null && !active && (session.unreadChat > 0 || session.pendingScreen() != null);
		int text = active ? Theme.TEXT : Theme.TEXT_DIM;
		Gfx.Face face = active ? Gfx.S : Gfx.R;
		boolean right = layout.alignment() == HudAlignment.RIGHT;
		boolean stacked = layout.stacked();
		boolean numbered = layout.alignment() == HudAlignment.JUSTIFIED;
		float center = left + w / 2f;
		HudMetrics.Lines metrics = HudMetrics.lines(session, index);
		int primaryHeight = metrics.secondary().isEmpty() ? h : h - HudMetrics.SECOND_LINE;
		float row = top + primaryHeight / 2f;
		float nameY = stacked ? top + primaryHeight - 17 : row;
		float infoY = stacked ? top + primaryHeight - 7 : row;

		// Keep the nickname and the ping centred independently, not as one variable-width group.
		String pingText = online ? Gfx.pingLabel(ping) : "";
		float pingWidth = online ? Gfx.width(pingText, Gfx.R, 7) + Gfx.SIGNAL_WIDTH + 3 : 11;
		String extras = metrics.primary();
		float available = w - (stacked ? 12 : 78) - pingWidth;
		if (!extras.isEmpty()) extras = Gfx.ellipsize(extras, Gfx.R, 7, available - 6);
		float extraWidth = extras.isEmpty() ? 0 : Gfx.width(extras, Gfx.R, 7) + 6;
		float infoWidth = pingWidth + extraWidth;
		float infoX = stacked ? center - infoWidth / 2 : right ? left + 7 : left + w - 7 - infoWidth;
		float pingX = right || stacked ? infoX : infoX + extraWidth;
		if (online) {
			Gfx.textMid(g, pingText, Gfx.R, 7, pingX, infoY, ping >= 0 ? Theme.TEXT_DIM : Theme.TEXT_MUTED);
			Gfx.pingBars(g, pingX + pingWidth, infoY + 3.5f, ping);
		} else {
			Gfx.dots(g, pingX, infoY, Theme.WARN);
		}
		if (!extras.isEmpty()) {
			float extraX = right || stacked ? infoX + pingWidth + 6 : infoX;
			Gfx.textMid(g, extras, Gfx.R, 7, extraX, infoY, Theme.TEXT_DIM);
		}

		if (!metrics.secondary().isEmpty()) {
			String extraRow = Gfx.ellipsize(metrics.secondary(), Gfx.R, 7, w - 14);
			float extraY = top + h - 7;
			if (stacked) Gfx.textCenter(g, extraRow, Gfx.R, 7, center, extraY, Theme.TEXT_DIM);
			else if (right) Gfx.textMid(g, extraRow, Gfx.R, 7, left + 7, extraY, Theme.TEXT_DIM);
			else Gfx.textRight(g, extraRow, Gfx.R, 7, left + w - 7, extraY, Theme.TEXT_DIM);
		}

		float maxName = stacked ? w - (numbered ? 16 : 54) : w - infoWidth - 42 - (mark ? 7 : 0);
		String name = Gfx.ellipsize(nick, face, 7, maxName);
		float nameWidth = Gfx.width(name, face, 7);
		float nameX = stacked ? center - nameWidth / 2 : right ? left + w - 7 - nameWidth : left + 27;
		Gfx.textMid(g, name, face, 7, nameX, nameY, text);
		float badgeY = numbered ? top + 6f : nameY;
		float badgeX = numbered ? center - 6 : right ? nameX - 18 : left + 9;
		Gfx.textCenter(g, String.valueOf(index + 1), Gfx.S, 7, badgeX, badgeY, active ? Theme.ACCENT_HI : Theme.TEXT_DIM);
		if (session == null) {
			Gfx.round(g, badgeX + 6, badgeY - 4, 8, 8, 2, Theme.CONTROL_HOVER);
			Gfx.icon(g, Icon.ACCOUNT, 8, badgeX + 10, badgeY, active ? Theme.ACCENT_HI : Theme.TEXT_DIM);
		} else {
			Faces.draw(g, Faces.skin(session), Math.round(badgeX + 6), Math.round(badgeY) - 4, 8);
			if (mark) {
				float markX = stacked ? left + w - 8 : right ? badgeX - 7 : nameX + nameWidth + 5;
				Gfx.circle(g, markX, badgeY, 2, session.pendingScreen() != null ? Theme.WARN : Theme.ACCENT_HI);
			}
		}
	}

	private static void renderFooter(GuiGraphicsExtractor g, int x, int ry, int width, int live) {
		if (live > MAX_ROWS) {
			Gfx.textMid(g, L10n.t("twinly.hud.more", live - MAX_ROWS), Gfx.R, 7, x + 8, ry + 4, Theme.TEXT_MUTED);
			ry += 11;
		}
		if (HudLayout.hints(TwinlyConfig.get())) {
			Gfx.rect(g, x + 1, ry + 1, width - 2, 1f / Gfx.scale(), 0x10FFFFFF);
			Gfx.textMid(g, L10n.t("twinly.hud.hint", modifierLabel()), Gfx.R, 7, x + 8, ry + 8, Theme.TEXT_MUTED);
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
