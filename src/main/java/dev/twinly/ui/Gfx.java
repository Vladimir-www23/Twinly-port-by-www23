package dev.twinly.ui;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.platform.Window;
import dev.twinly.L10n;
import dev.twinly.TwinlyConfig;
import dev.twinly.UiScale;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ARGB;

/**
 * Drawing in physical pixels: anti-aliased rounded rectangles and crisp TTF text.
 *
 * <p>Minecraft samples glyph atlases with NEAREST filtering, so TTF text is only sharp when
 * the font is rasterized at the GUI scale and its baseline lands on a physical pixel. Twinly
 * uses packaged fonts at integer scales and {@link PixelText} for intermediate zoom levels.
 */
public final class Gfx {
	private Gfx() {}

	public enum Face {
		REGULAR("r", "inter_regular.ttf"), SEMIBOLD("s", "inter_semibold.ttf"), CODICON("i", "codicon.ttf");

		final String key, file;

		Face(String key, String file) {
			this.key = key;
			this.file = file;
		}
	}

	public static final Face R = Face.REGULAR;
	public static final Face S = Face.SEMIBOLD;
	/** Inter cap height in em. */
	private static final float CAP = 0.727f;
	// Cache only immutable resource IDs + styles, never user text, glyphs or widths.
	// Indexed by face, atlas zoom (1..6) and bundled size (up to 13).
	private static final Style[][][] FONT_STYLES = new Style[Face.values().length][6][14];
	private static final Map<Integer, Identifier> DISCS = new HashMap<>();
	private static final Map<Integer, Identifier> SHADOWS = new HashMap<>();

	/** Twinly UI scale in effect, 0 when none is pushed (then the Minecraft GUI scale applies). */
	private static int pushed;

	/** Physical pixels per Twinly UI unit. */
	public static int scale() {
		return pushed > 0 ? pushed : mcScale();
	}

	private static int mcScale() {
		return Math.max(1, Minecraft.getInstance().getWindow().getGuiScale());
	}

	/**
	 * Scale for Twinly screens: the player's Minecraft GUI scale, nothing of our own. Minecraft keeps
	 * at least 320 x 240 units, so layouts shrink to that (dialogs scroll, see HubScreen).
	 */
	public static int screenScale() {
		return clampScale(mcScale());
	}

	/** Migrate only once the window and Minecraft GUI scale are available, not at mod init. */
	private static TwinlyConfig scaleConfig() {
		TwinlyConfig config = TwinlyConfig.get();
		if (config.needsScaleMigration()) {
			Window window = Minecraft.getInstance().getWindow();
			if (window.getWidth() > 0 && window.getHeight() > 0 && window.getGuiScale() > 0) {
				config.migrateScales(screenScale(), menuLimits(), notificationLimits(), hudLimits(true));
				TwinlyConfig.save();
			}
		}
		return config;
	}

	private static UiScale limits(int width, int height) {
		Window window = Minecraft.getInstance().getWindow();
		return UiScale.fit(window.getWidth(), window.getHeight(), width, height, screenScale());
	}

	private static UiScale menuLimits() {
		return limits(320, 240); // Smallest supported hub and scrollable dialogs.
	}

	private static UiScale notificationLimits() {
		Window window = Minecraft.getInstance().getWindow();
		return notificationLimits(window);
	}

	static UiScale notificationLimits(Window window) {
		UiScale range = UiScale.notifications(window.getWidth(), window.getHeight(), screenScale());
		return OverlaySpace.fit(range, window.getHeight(), mcScale(), NotificationLayout.STACK_HEIGHT);
	}

	static float unitsPerGamePixel(int virtualWidth) {
		// The virtual size is rounded down. Round the protected area up.
		return (virtualWidth + 1f) * mcScale() / Math.max(1, Minecraft.getInstance().getWindow().getWidth());
	}

	private static UiScale hudLimits(boolean preview) {
		return hudLimits(Hud.currentLayout(preview));
	}

	private static UiScale hudLimits(HudLayout layout) {
		Window window = Minecraft.getInstance().getWindow();
		UiScale range = UiScale.accounts(window.getWidth(), window.getHeight(), layout.width(), layout.height(), screenScale());
		return OverlaySpace.fit(range, window.getHeight(), mcScale(), layout.height() + 12);
	}

	static float hubScale() {
		return menuLimits().pixels(scaleConfig().hubScalePercent);
	}

	static float notificationScale() {
		return notificationLimits().pixels(scaleConfig().notificationScalePercent);
	}

	static float bannerScale() {
		return bannerScale(scaleConfig().bannerScalePercent);
	}

	static float bannerScale(int percent) {
		if (percent <= UiScale.MAX) return notificationLimits().pixels(percent);
		Window w = Minecraft.getInstance().getWindow();
		UiScale hard = OverlaySpace.fit(limits(280, 50), w.getHeight(), mcScale(), 50);
		return notificationLimits(w).overlayPixels(percent, hard);
	}

	public static float hudScale() {
		return hudScale(true);
	}

	static float hudScale(boolean preview) {
		return hudScale(Hud.currentLayout(preview));
	}

	static float hudScale(HudLayout layout) {
		int percent = hudScalePercent();
		if (percent <= UiScale.MAX) return hudLimits(layout).pixels(percent);
		Window w = Minecraft.getInstance().getWindow();
		UiScale hard = OverlaySpace.fit(limits(layout.width() + 12, layout.height() + 12),
			w.getHeight(), mcScale(), layout.height() + 12);
		return hudLimits(layout).overlayPixels(percent, hard);
	}

	static int hudScalePercent() {
		return scaleConfig().hudScalePercent();
	}

	static int menuPercentFor(float pixels) {
		return menuLimits().percent(pixels);
	}

	static int hudPercentFor(float pixels) {
		return hudLimits(true).percent(pixels);
	}

	/** A widget can use a fractional transform while choosing the nearest available font atlas. */
	static int beginWidget(GuiGraphicsExtractor g, float pixelsPerUnit) {
		int previous = pushed;
		float parentScale = previous == 0 ? mcScale() : previous;
		g.pose().pushMatrix();
		g.pose().scale(pixelsPerUnit / parentScale);
		pushed = clampScale(Math.round(pixelsPerUnit));
		return previous;
	}

	static void endWidget(GuiGraphicsExtractor g, int previous) {
		g.pose().popMatrix();
		pushed = previous;
	}

	private static int clampScale(int s) {
		return Math.max(1, Math.min(6, s));
	}

	/** Starts drawing in Twinly units of the given scale. Pair with {@link #end}. */
	public static void begin(GuiGraphicsExtractor g, float uiScale) {
		g.pose().pushMatrix();
		g.pose().scale(uiScale / mcScale());
		pushed = clampScale(Math.round(uiScale));
	}

	public static void end(GuiGraphicsExtractor g) {
		g.pose().popMatrix();
		pushed = 0;
	}

	/** Window size in Twinly units of the given scale. */
	public static int uiWidth(float uiScale) {
		return (int) (Minecraft.getInstance().getWindow().getWidth() / uiScale);
	}

	public static int uiHeight(float uiScale) {
		return (int) (Minecraft.getInstance().getWindow().getHeight() / uiScale);
	}

	/** Mouse position in Twinly units of the given scale. */
	public static double mouseX(float uiScale) {
		Minecraft mc = Minecraft.getInstance();
		Window w = mc.getWindow();
		return mc.mouseHandler.xpos() * w.getWidth() / Math.max(1, w.getScreenWidth()) / uiScale;
	}

	public static double mouseY(float uiScale) {
		Minecraft mc = Minecraft.getInstance();
		Window w = mc.getWindow();
		return mc.mouseHandler.ypos() * w.getHeight() / Math.max(1, w.getScreenHeight()) / uiScale;
	}

	private static Font mcFont() {
		return Minecraft.getInstance().font;
	}

	private static Style fontStyle(Face face, int size) {
		int zoom = Math.min(6, scale());
		Style[] styles = FONT_STYLES[face.ordinal()][zoom - 1];
		boolean bundled = size >= 0 && size < styles.length;
		if (bundled && styles[size] != null) return styles[size];
		Identifier id = Identifier.fromNamespaceAndPath("twinly", face.key + size + "_" + zoom);
		Style style = Style.EMPTY.withFont(new FontDescription.Resource(id));
		if (bundled) styles[size] = style;
		return style;
	}

	/** Sizes: 7, 8, 10, 13. */
	public static FontDescription font(Face face, int size) {
		return fontStyle(face, size).getFont();
	}

	public static Component text(String s, Face face, int size) {
		return styledText(s, fontStyle(face, size));
	}

	/** Build a single literal for Inter-only labels; split fallback runs in the same pass. */
	static Component styledText(String s, Style font) {
		MutableComponent runs = null;
		boolean custom = true;
		int start = 0;
		for (int i = 0; i < s.length(); ) {
			int cp = s.codePointAt(i);
			boolean supported = InterCoverage.contains(cp);
			if (supported != custom) {
				if (runs == null) runs = Component.empty();
				if (start < i) runs.append(Component.literal(s.substring(start, i)).setStyle(custom ? font : Style.EMPTY));
				start = i;
				custom = supported;
			}
			i += Character.charCount(cp);
		}
		MutableComponent tail = Component.literal(s.substring(start)).setStyle(custom ? font : Style.EMPTY);
		return runs == null ? tail : runs.append(tail);
	}

	public static float width(String s, Face face, int size) {
		return mcFont().getSplitter().stringWidth(text(s, face, size));
	}

	public static float capHeight(int size) {
		return CAP * size;
	}

	public static String ellipsize(String s, Face face, int size, float maxWidth) {
		if (width(s, face, size) <= maxWidth) return s;
		float dots = width("…", face, size);
		if (maxWidth <= dots) return "…";
		StringBuilder head = new StringBuilder();
		mcFont().getSplitter().headByWidth(text(s, face, size), (int) (maxWidth - dots), Style.EMPTY)
			.visit(part -> { head.append(part); return java.util.Optional.empty(); });
		return head.toString().stripTrailing() + "…";
	}

	static List<String> wrapChat(String message, Face face, int size, float maxWidth) {
		return mcFont().getSplitter().splitLines(text(message, face, size), Math.max(1, (int) maxWidth), Style.EMPTY)
			.stream().map(FormattedText::getString).toList();
	}

	/** Greedy word wrap; the last allowed line is ellipsized if text remains. */
	public static List<String> wrap(String s, Face face, int size, float maxWidth, int maxLines) {
		List<String> out = new ArrayList<>();
		StringBuilder line = new StringBuilder();
		String[] words = s.split(" ");
		for (int i = 0; i < words.length; i++) {
			String word = words[i];
			String test = line.isEmpty() ? word : line + " " + word;
			if (width(test, face, size) <= maxWidth || line.isEmpty()) {
				line.setLength(0);
				line.append(test);
				continue;
			}
			if (out.size() == maxLines - 1) {
				StringBuilder rest = new StringBuilder(line);
				for (int j = i; j < words.length; j++) rest.append(' ').append(words[j]);
				out.add(ellipsize(rest.toString(), face, size, maxWidth));
				return out;
			}
			out.add(line.toString());
			line.setLength(0);
			line.append(word);
		}
		if (!line.isEmpty()) out.add(out.size() == maxLines - 1 || maxLines <= 0 ? ellipsize(line.toString(), face, size, maxWidth) : line.toString());
		return out;
	}

	/** Wrapped paragraph, lines centred on {@code cy + i * lineH}. Returns the number of lines. */
	public static int paragraph(GuiGraphicsExtractor g, String s, Face face, int size, float x, float cy, float maxWidth, float lineH, int maxLines, int color) {
		List<String> lines = wrap(s, face, size, maxWidth, maxLines);
		for (int i = 0; i < lines.size(); i++) textMid(g, lines.get(i), face, size, x, cy + i * lineH, color);
		return lines.size();
	}

	/** Text with the top of its capitals at {@code y}. */
	public static void text(GuiGraphicsExtractor g, String s, Face face, int size, float x, float y, int color) {
		if (ARGB.alpha(color) < 4) return;
		baseline(g, text(s, face, size), face, size, x, y + capHeight(size), color);
	}

	/** Text vertically centred on {@code cy}. */
	public static void textMid(GuiGraphicsExtractor g, String s, Face face, int size, float x, float cy, int color) {
		text(g, s, face, size, x, cy - capHeight(size) / 2f, color);
	}

	public static void textRight(GuiGraphicsExtractor g, String s, Face face, int size, float right, float cy, int color) {
		textMid(g, s, face, size, right - width(s, face, size), cy, color);
	}

	public static void textCenter(GuiGraphicsExtractor g, String s, Face face, int size, float cx, float cy, int color) {
		textMid(g, s, face, size, cx - width(s, face, size) / 2f, cy, color);
	}

	private static void baseline(GuiGraphicsExtractor g, Component component, Face face, int size,
			float x, float baseline, int color) {
		var pose = g.pose();
		int gui = mcScale();
		float sx = pose.m00() * gui, sy = pose.m11() * gui;
		if (!(sx > 0 && sy > 0) || Math.abs(sx - sy) > .0001f || pose.m01() != 0 || pose.m10() != 0) {
			pose.pushMatrix();
			try {
				pose.translate(x, baseline - 7f);
				g.text(mcFont(), component, 0, 0, color, false);
			} finally {
				pose.popMatrix();
			}
			return;
		}
		float px = PixelText.snap(x, sx, pose.m20() * gui);
		float py = PixelText.snap(baseline, sy, pose.m21() * gui) - 7f;
		pose.pushMatrix();
		try {
			pose.translate(px, py);
			g.text(PixelText.forScale(face, size, sx), component, 0, 0, color, false);
		} finally {
			pose.popMatrix();
		}
	}

	/** Codicon centred on (cx, cy). Sizes: 8, 10, 12. */
	public static void icon(GuiGraphicsExtractor g, int codepoint, int size, float cx, float cy, int color) {
		if (ARGB.alpha(color) < 4) return;
		Component c = Component.literal(Character.toString(codepoint)).setStyle(fontStyle(Face.CODICON, size));
		baseline(g, c, Face.CODICON, size, cx - size / 2f, cy + size / 2f, color);
	}

	// shapes

	public static void rect(GuiGraphicsExtractor g, float x, float y, float w, float h, int color) {
		int gs = scale();
		pxRect(g, Math.round(x * gs), Math.round(y * gs), Math.round((x + w) * gs), Math.round((y + h) * gs), color);
	}

	private static void pxRect(GuiGraphicsExtractor g, int x0, int y0, int x1, int y1, int color) {
		if (x1 <= x0 || y1 <= y0 || ARGB.alpha(color) == 0) return;
		int gs = scale();
		g.pose().pushMatrix();
		g.pose().scale(1f / gs, 1f / gs);
		g.fill(x0, y0, x1, y1, color);
		g.pose().popMatrix();
	}

	/** Rounded rectangle with anti-aliased corners. */
	public static void round(GuiGraphicsExtractor g, float x, float y, float w, float h, float r, int color) {
		int gs = scale();
		roundPx(g, Math.round(x * gs), Math.round(y * gs), Math.round((x + w) * gs), Math.round((y + h) * gs), r * gs, color);
	}

	/** Rounded panel with a 1 physical pixel border. Use opaque-ish fills: the border is drawn under it. */
	public static void panel(GuiGraphicsExtractor g, float x, float y, float w, float h, float r, int fill, int border) {
		int gs = scale();
		int x0 = Math.round(x * gs), y0 = Math.round(y * gs), x1 = Math.round((x + w) * gs), y1 = Math.round((y + h) * gs);
		if (ARGB.alpha(border) > 0) roundPx(g, x0, y0, x1, y1, r * gs, border);
		roundPx(g, x0 + 1, y0 + 1, x1 - 1, y1 - 1, r * gs - 1, fill);
	}

	public static void circle(GuiGraphicsExtractor g, float cx, float cy, float radius, int color) {
		round(g, cx - radius, cy - radius, radius * 2, radius * 2, radius, color);
	}

	/**
	 * Rounded rectangle in physical pixels: four corner quads from a cached coverage texture and
	 * three fills. Seven draw calls whatever the radius (the old per-pixel version issued hundreds).
	 */
	private static void roundPx(GuiGraphicsExtractor g, int x0, int y0, int x1, int y1, float rad, int color) {
		int w = x1 - x0, h = y1 - y0;
		if (w <= 0 || h <= 0 || ARGB.alpha(color) == 0) return;
		int r = Math.min(Math.round(rad), Math.min(w, h) / 2);
		int gs = scale();
		g.pose().pushMatrix();
		g.pose().scale(1f / gs, 1f / gs);
		if (r <= 0) {
			g.fill(x0, y0, x1, y1, color);
		} else {
			Identifier tex = disc(r);
			int s = r * 2;
			// Two textured quads sharing an edge drop a pixel row/column on some setups (a visible
			// line through circles and pills), so whole halves are drawn as one quad where possible.
			if (w == s && h == s) {
				g.blit(RenderPipelines.GUI_TEXTURED, tex, x0, y0, 0, 0, s, s, s, s, color);
			} else if (h == s) {
				g.blit(RenderPipelines.GUI_TEXTURED, tex, x0, y0, 0, 0, r, s, s, s, color);
				g.blit(RenderPipelines.GUI_TEXTURED, tex, x1 - r, y0, r, 0, r, s, s, s, color);
				g.fill(x0 + r, y0, x1 - r, y1, color);
			} else if (w == s) {
				g.blit(RenderPipelines.GUI_TEXTURED, tex, x0, y0, 0, 0, s, r, s, s, color);
				g.blit(RenderPipelines.GUI_TEXTURED, tex, x0, y1 - r, 0, r, s, r, s, s, color);
				g.fill(x0, y0 + r, x1, y1 - r, color);
			} else {
				g.blit(RenderPipelines.GUI_TEXTURED, tex, x0, y0, 0, 0, r, r, s, s, color);
				g.blit(RenderPipelines.GUI_TEXTURED, tex, x1 - r, y0, r, 0, r, r, s, s, color);
				g.blit(RenderPipelines.GUI_TEXTURED, tex, x0, y1 - r, 0, r, r, r, s, s, color);
				g.blit(RenderPipelines.GUI_TEXTURED, tex, x1 - r, y1 - r, r, r, r, r, s, s, color);
				if (w > s) {
					g.fill(x0 + r, y0, x1 - r, y0 + r, color);
					g.fill(x0 + r, y1 - r, x1 - r, y1, color);
				}
				if (h > s) g.fill(x0, y0 + r, x1, y1 - r, color);
			}
		}
		g.pose().popMatrix();
	}

	/** White disc of radius r (2r x 2r), alpha = anti-aliased coverage. */
	private static Identifier disc(int r) {
		return DISCS.computeIfAbsent(r, rr -> {
			float[] cov = corner(rr);
			int s = rr * 2;
			NativeImage img = new NativeImage(s, s, false);
			for (int y = 0; y < s; y++) {
				int i = y < rr ? y : s - 1 - y;
				for (int x = 0; x < s; x++) {
					int j = x < rr ? x : s - 1 - x;
					img.setPixel(x, y, ARGB.color(Math.round(cov[i * rr + j] * 255), 255, 255, 255));
				}
			}
			return register("disc_" + rr, img);
		});
	}

	private static Identifier register(String name, NativeImage img) {
		Identifier id = Identifier.fromNamespaceAndPath("twinly", "dynamic/" + name);
		Minecraft.getInstance().getTextureManager().register(id, new DynamicTexture(() -> "twinly " + name, img));
		return id;
	}

	/** Coverage of the top-left corner pixels of a circle with radius r, row-major. */
	private static float[] corner(int r) {
		float[] cov = new float[r * r];
		for (int i = 0; i < r; i++) {
			for (int j = 0; j < r; j++) {
				// 4x4 supersampling
				int inside = 0;
				for (int sy = 0; sy < 4; sy++) {
					for (int sx = 0; sx < 4; sx++) {
						double dx = r - (j + (sx + 0.5) / 4.0);
						double dy = r - (i + (sy + 0.5) / 4.0);
						if (dx * dx + dy * dy <= (double) r * r) inside++;
					}
				}
				cov[i * r + j] = inside / 16f;
			}
		}
		return cov;
	}

	private static final float SHADOW_ALPHA = 0.3f;

	/** Soft drop shadow around a rounded rectangle: a cached 9-slice texture, nine draw calls. */
	public static void shadow(GuiGraphicsExtractor g, float x, float y, float w, float h, float r, float size, float strength) {
		if (strength <= 0.01f) return;
		int gs = scale();
		int x0 = Math.round(x * gs), y0 = Math.round(y * gs), x1 = Math.round((x + w) * gs), y1 = Math.round((y + h) * gs);
		int rp = Math.min(Math.round(r * gs), Math.min(x1 - x0, y1 - y0) / 2);
		int sp = Math.max(2, Math.round(size * gs));
		int c = rp + sp, ts = c * 2 + 1;
		Identifier tex = SHADOWS.computeIfAbsent(rp * 4096 + sp, k -> shadowTexture(rp, sp));
		int X0 = x0 - sp, Y0 = y0 - sp + gs * 2, X1 = x1 + sp, Y1 = y1 + sp + gs * 2;
		int iw = X1 - X0 - c * 2, ih = Y1 - Y0 - c * 2;
		int tint = ARGB.color(Math.round(Math.min(1f, strength) * 255), 255, 255, 255);
		g.pose().pushMatrix();
		g.pose().scale(1f / gs, 1f / gs);
		var p = RenderPipelines.GUI_TEXTURED;
		g.blit(p, tex, X0, Y0, 0, 0, c, c, ts, ts, tint);
		g.blit(p, tex, X1 - c, Y0, c + 1, 0, c, c, ts, ts, tint);
		g.blit(p, tex, X0, Y1 - c, 0, c + 1, c, c, ts, ts, tint);
		g.blit(p, tex, X1 - c, Y1 - c, c + 1, c + 1, c, c, ts, ts, tint);
		if (iw > 0) {
			g.blit(p, tex, X0 + c, Y0, c, 0, iw, c, 1, c, ts, ts, tint);
			g.blit(p, tex, X0 + c, Y1 - c, c, c + 1, iw, c, 1, c, ts, ts, tint);
		}
		if (ih > 0) {
			g.blit(p, tex, X0, Y0 + c, 0, c, c, ih, c, 1, ts, ts, tint);
			g.blit(p, tex, X1 - c, Y0 + c, c + 1, c, c, ih, c, 1, ts, ts, tint);
		}
		if (iw > 0 && ih > 0) g.fill(X0 + c, Y0 + c, X1 - c, Y1 - c, ARGB.color(Math.round(SHADOW_ALPHA * Math.min(1f, strength) * 255), 0, 0, 0));
		g.pose().popMatrix();
	}

	private static Identifier shadowTexture(int rp, int sp) {
		int c = rp + sp, ts = c * 2 + 1;
		NativeImage img = new NativeImage(ts, ts, false);
		float mid = c + 0.5f;
		for (int y = 0; y < ts; y++) {
			for (int x = 0; x < ts; x++) {
				float dx = Math.max(0, Math.abs(x + 0.5f - mid) - 0.5f);
				float dy = Math.max(0, Math.abs(y + 0.5f - mid) - 0.5f);
				float d = (float) Math.sqrt(dx * dx + dy * dy) - rp;
				float t = Math.max(0, Math.min(1, d / sp));
				float a = SHADOW_ALPHA * (1 - t) * (1 - t);
				img.setPixel(x, y, ARGB.color(Math.round(a * 255), 0, 0, 0));
			}
		}
		return register("shadow_" + rp + "_" + sp, img);
	}

	static final int SIGNAL_WIDTH = 11;

	/** Five bars ending at the given right edge. Unknown ping leaves every bar unlit. */
	public static float pingBars(GuiGraphicsExtractor g, float right, float baseline, int ms) {
		signalBars(g, right, baseline, TwinlyConfig.get().pingBars(ms));
		return SIGNAL_WIDTH;
	}

	static void signalBars(GuiGraphicsExtractor g, float right, float baseline, int bars) {
		int color = Theme.signalColor(bars);
		float x = right - SIGNAL_WIDTH;
		for (int i = 0; i < 5; i++) {
			float bh = 2f + i * 1.25f;
			rect(g, x + i * 2.4f, baseline - bh, 1.4f, bh, i < bars ? color : 0x2EFFFFFF);
		}
	}

	public static String pingLabel(int ms) {
		return ms < 0 ? "—" : L10n.t("twinly.unit.ms", ms);
	}

	/** Three dots pulsing in turn, for "in progress". */
	public static void dots(GuiGraphicsExtractor g, float x, float cy, int color) {
		long t = System.currentTimeMillis();
		for (int i = 0; i < 3; i++) {
			float phase = (float) (((t / 1000.0) * 2.2 - i * 0.22) % 1.0);
			float a = 0.25f + 0.75f * (float) Math.pow(Math.sin(Math.PI * Math.max(0, phase)), 2);
			circle(g, x + i * 4 + 1.25f, cy, 1.25f, ARGB.multiplyAlpha(color, a));
		}
	}
}
