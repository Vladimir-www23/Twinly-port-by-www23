package dev.twinly.ui;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.IntPredicate;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.ARGB;
import org.jspecify.annotations.Nullable;
import com.mojang.blaze3d.platform.InputConstants;

/**
 * Base for Twinly screens: immediate-mode UI. Controls are drawn and registered as hit areas in
 * the same pass, so layout lives in one place and reflows every frame.
 *
 * <p>Layout is in Twinly units ({@link Gfx#screenScale()} physical pixels each), not in Minecraft
 * GUI units: {@link #uiW} x {@link #uiH} is the window, and the scale shrinks when a large GUI
 * scale would not leave room for the panel.
 */
public abstract class TwinlyScreen extends Screen {
	public enum Style { PRIMARY, SECONDARY, GHOST, DANGER }

	/** Keep a stable target per control. Draw a draft while captured; only release commits. */
	@FunctionalInterface
	protected interface Drag {
		void release(double x, double y);
	}

	private record Hit(int x0, int y0, int x1, int y1, Runnable action, boolean silent, @Nullable Drag drag) {
		Hit(int x0, int y0, int x1, int y1, Runnable action, boolean silent) {
			this(x0, y0, x1, y1, action, silent, null);
		}

		boolean contains(double mx, double my) {
			return mx >= x0 && my >= y0 && mx < x1 && my < y1;
		}
	}

	private record ScrollArea(String key, int x, int y, int w, int h, float max) {}

	/** Single-line text input drawn by {@link #field}. */
	public static final class TextField {
		public String value = "";
		final int maxLength;
		final IntPredicate allowed;
		public boolean secret;
		@Nullable Runnable onEnter;
		@Nullable Runnable onTab;
		@Nullable Runnable onChange;

		public TextField(int maxLength, IntPredicate allowed) {
			this.maxLength = maxLength;
			this.allowed = allowed;
		}
	}

	protected final @Nullable Screen parent;
	protected final Anim anim = new Anim();
	private final List<Hit> hits = new ArrayList<>();
	private final List<ScrollArea> scrollAreas = new ArrayList<>();
	private final Map<String, float[]> scrolls = new HashMap<>();
	/** Visible rectangle of the scroll regions open right now, innermost last (x0, y0, x1, y1). */
	private final java.util.ArrayDeque<int[]> clips = new java.util.ArrayDeque<>();
	private int @Nullable [] clip;
	private final long openedAt = System.currentTimeMillis();
	protected int mouseX, mouseY;
	/** Physical pixels per layout unit, and the window size in layout units. */
	protected float ui = 1;
	protected int uiW, uiH;
	protected @Nullable TextField focused;
	protected boolean suppressHover;
	private @Nullable String tooltip;
	private @Nullable Drag captured;
	private int captureButton;

	protected TwinlyScreen(Component title, @Nullable Screen parent) {
		super(title);
		this.parent = parent;
	}

	protected final void focus(@Nullable TextField field) {
		if ((focused == null) != (field == null)) minecraft.onTextInputFocusChange(this, field != null);
		focused = field;
	}

	@Override
	public void removed() {
		captured = null;
		focus(null);
		super.removed();
	}

	protected float openProgress() {
		return Anim.easeOutCubic((System.currentTimeMillis() - openedAt) / 220f);
	}

	@Override
	public void extractBackground(GuiGraphicsExtractor g, int mx, int my, float delta) {
		if (this.minecraft.level == null) this.extractPanorama(g, delta);
		this.extractBlurredBackground(g);
		g.fill(0, 0, this.width, this.height, ARGB.multiplyAlpha(Theme.SCRIM, openProgress()));
	}

	@Override
	public final void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
		hits.clear();
		scrollAreas.clear();
		clips.clear();
		clip = null;
		anim.frame();
		for (float[] s : scrolls.values()) s[0] += (s[1] - s[0]) * Math.min(1f, anim.dt() * 18f);
		updateUnits();
		this.mouseX = (int) Math.floor(Gfx.mouseX(ui));
		this.mouseY = (int) Math.floor(Gfx.mouseY(ui));
		tooltip = null;
		Gfx.begin(g, ui);
		try {
			float lift = Math.round((1 - openProgress()) * 6 * ui) / ui;
			g.pose().pushMatrix();
			g.pose().translate(0, lift);
			draw(g, delta);
			g.pose().popMatrix();
			if (tooltip != null) drawTooltip(g, tooltip);
		} finally {
			Gfx.end(g);
		}
		super.extractRenderState(g, mx, my, delta);
	}

	/** Physical pixels per layout unit for this screen. */
	protected float unitScale() {
		return Gfx.screenScale();
	}

	protected void updateUnits() {
		ui = unitScale();
		uiW = Gfx.uiWidth(ui);
		uiH = Gfx.uiHeight(ui);
	}

	/** Shows a hint next to the mouse this frame. */
	protected void tooltip(String text) {
		tooltip = text;
	}

	private void drawTooltip(GuiGraphicsExtractor g, String text) {
		float measured = 0;
		for (String line : text.split("\\R")) measured = Math.max(measured, Gfx.width(line, Gfx.R, 7));
		int w = Math.min(uiW - 8, (int) Math.ceil(measured) + 13);
		List<String> lines = Gfx.wrapChat(text, Gfx.R, 7, w - 12);
		float h = 7 + lines.size() * 9;
		float x = Math.min(mouseX + 8, uiW - w - 4);
		float y = mouseY + 12 + h > uiH - 4 ? Math.max(4, mouseY - h - 6) : mouseY + 12;
		Gfx.panel(g, x, y, w, h, 4, Theme.PANEL, 0x24FFFFFF);
		for (int i = 0; i < lines.size(); i++) Gfx.textMid(g, lines.get(i), Gfx.R, 7, x + 6, y + 8 + i * 9, Theme.TEXT);
	}

	/** Main content. */
	protected abstract void draw(GuiGraphicsExtractor g, float delta);

	// hit areas

	protected boolean hovered(int x, int y, int w, int h) {
		if (suppressHover || captured != null) return false;
		if (clip != null && (mouseX < clip[0] || mouseY < clip[1] || mouseX >= clip[2] || mouseY >= clip[3])) return false;
		return mouseX >= x && mouseY >= y && mouseX < x + w && mouseY < y + h;
	}

	/** Registers a clickable area. Later registrations win (drawn on top). */
	protected void hit(int x, int y, int w, int h, Runnable action) {
		register(x, y, w, h, action, null);
	}

	protected final void dragHit(int x, int y, int w, int h, Drag target) {
		register(x, y, w, h, () -> {}, target);
	}

	/** Escape cancels the current draft before a modal can close or change. */
	protected final boolean cancelDrag() {
		if (captured == null) return false;
		captured = null;
		return true;
	}

	protected final boolean dragging(Drag target) {
		return target == captured;
	}

	private void register(int x, int y, int w, int h, Runnable action, @Nullable Drag target) {
		int x0 = x, y0 = y, x1 = x + w, y1 = y + h;
		if (clip != null) {
			x0 = Math.max(x0, clip[0]);
			y0 = Math.max(y0, clip[1]);
			x1 = Math.min(x1, clip[2]);
			y1 = Math.min(y1, clip[3]);
			if (x1 <= x0 || y1 <= y0) return;
		}
		hits.add(new Hit(x0, y0, x1, y1, action, false, target));
	}

	/** Swallows clicks on everything drawn before (for modals). */
	protected void block(int x, int y, int w, int h, Runnable onOutside) {
		hits.add(new Hit(Integer.MIN_VALUE / 2, Integer.MIN_VALUE / 2, Integer.MAX_VALUE / 2, Integer.MAX_VALUE / 2, onOutside, true));
		hits.add(new Hit(x, y, x + w, y + h, () -> {}, true));
	}

	// scrolling

	/**
	 * Starts a clipped, scrollable region and returns the scroll offset in whole units. The rest
	 * (whole physical pixels) is applied as a translation until {@link #endScroll}, so content laid
	 * out on the unit grid still moves pixel by pixel instead of jumping a unit at a time.
	 */
	protected float beginScroll(GuiGraphicsExtractor g, String key, int x, int y, int w, int h, float contentH) {
		float max = Math.max(0, contentH - h);
		float[] s = scrolls.computeIfAbsent(key, k -> new float[2]);
		s[1] = Math.max(0, Math.min(max, s[1]));
		s[0] = Math.max(0, Math.min(max, s[0]));
		int[] c = {x, y, x + w, y + h};
		if (clip != null) {
			// Nested in another scroll region (a list inside a scrolling dialog): only the overlap shows.
			c = new int[] {Math.max(c[0], clip[0]), Math.max(c[1], clip[1]), Math.min(c[2], clip[2]), Math.min(c[3], clip[3])};
			clips.push(clip);
		}
		clip = c;
		scrollAreas.add(new ScrollArea(key, c[0], c[1], Math.max(0, c[2] - c[0]), Math.max(0, c[3] - c[1]), max));
		g.enableScissor(x, y, x + w, y + h);
		int gs = Gfx.scale();
		int px = Math.round(s[0] * gs);
		int whole = px / gs;
		g.pose().pushMatrix();
		g.pose().translate(0, -(px - whole * gs) / (float) gs);
		return whole;
	}

	protected void endScroll(GuiGraphicsExtractor g, String key, int x, int y, int w, int h) {
		endScroll(g, key, x, y, w, h, x + w - 3);
	}

	/** Ends a scroll region with the scrollbar at {@code barX} (it may sit outside the region). */
	protected void endScroll(GuiGraphicsExtractor g, String key, int x, int y, int w, int h, float barX) {
		g.pose().popMatrix();
		g.disableScissor();
		clip = clips.poll();
		float[] s = scrolls.get(key);
		ScrollArea area = scrollAreas.stream().filter(a -> a.key.equals(key)).findFirst().orElse(null);
		if (s == null || area == null || area.max <= 0) return;
		float trackH = h - 4;
		float thumbH = Math.max(16, trackH * h / (h + area.max));
		float ty = y + 2 + (trackH - thumbH) * (s[0] / area.max);
		Gfx.round(g, barX, ty, 2, thumbH, 1, 0x40FFFFFF);
	}

	@Override
	public boolean mouseScrolled(double guiX, double guiY, double dx, double dy) {
		if (captured != null) return true;
		updateUnits();
		double mx = Gfx.mouseX(ui), my = Gfx.mouseY(ui);
		for (int i = scrollAreas.size() - 1; i >= 0; i--) {
			ScrollArea a = scrollAreas.get(i);
			if (mx >= a.x && my >= a.y && mx < a.x + a.w && my < a.y + a.h) {
				float[] s = scrolls.get(a.key);
				s[1] = Math.max(0, Math.min(a.max, s[1] - (float) dy * 28));
				return true;
			}
		}
		return super.mouseScrolled(guiX, guiY, dx, dy);
	}

	/** Jumps to the end of a scroll area (clamped on its next frame): chat-style "show newest". */
	protected void scrollToEnd(String key) {
		scrollTo(key, Float.MAX_VALUE);
	}

	protected void scrollTo(String key, float offset) {
		float[] s = scrolls.computeIfAbsent(key, k -> new float[2]);
		s[0] = s[1] = offset;
	}

	/** True if the area is scrolled to (within a line of) its end. */
	protected boolean atScrollEnd(String key, float contentH, int h) {
		float[] s = scrolls.get(key);
		return s == null || s[1] >= Math.max(0, contentH - h) - 12;
	}

	protected void resetScroll(String key) {
		scrolls.remove(key);
	}

	// controls

	protected int buttonWidth(String label) {
		return Math.round(Gfx.width(label, Gfx.S, 8)) + 22;
	}

	protected int buttonWidth(String label, int icon) {
		return buttonWidth(label) + buttonIconSpan(label, icon);
	}

	// The gap belongs between an icon and its label, never beside a compact icon.
	private static int buttonIconSpan(String label, int icon) {
		return icon == 0 ? 0 : label.isEmpty() ? 8 : 12;
	}

	protected void button(GuiGraphicsExtractor g, int x, int y, int w, int h, String label, Style style, Runnable action) {
		button(g, x, y, w, h, label, 0, style, true, action);
	}

	protected void button(GuiGraphicsExtractor g, int x, int y, int w, int h, String label, int icon, Style style, boolean enabled, Runnable action) {
		boolean hover = enabled && hovered(x, y, w, h);
		float t = anim.to("btn:" + label + ":" + x + ":" + y, hover);
		int fill;
		int text = Theme.TEXT;
		switch (style) {
			case PRIMARY -> fill = enabled ? ARGB.srgbLerp(t, Theme.ACCENT, Theme.ACCENT_HI) : Theme.CONTROL;
			case SECONDARY -> fill = ARGB.srgbLerp(t, Theme.CONTROL, Theme.CONTROL_HOVER);
			case DANGER -> {
				fill = ARGB.srgbLerp(t, 0x33F2546B, 0x55F2546B);
				text = Theme.DANGER;
			}
			default -> {
				fill = ARGB.multiplyAlpha(0x14FFFFFF, t);
				text = ARGB.srgbLerp(t, Theme.TEXT_DIM, Theme.TEXT);
			}
		}
		if (!enabled) text = Theme.TEXT_MUTED;
		Gfx.round(g, x, y, w, h, 5, fill);
		int iconSpan = buttonIconSpan(label, icon);
		float lw = Gfx.width(label, Gfx.S, 8) + iconSpan;
		float lx = x + (w - lw) / 2f;
		if (icon != 0) {
			Gfx.icon(g, icon, 8, lx + 4, y + h / 2f, text);
			lx += iconSpan;
		}
		if (!label.isEmpty()) Gfx.textMid(g, label, Gfx.S, 8, lx, y + h / 2f, text);
		if (enabled) hit(x, y, w, h, action);
	}

	/** Square icon button. */
	protected void iconButton(GuiGraphicsExtractor g, int x, int y, int size, int icon, int color, int hoverColor, Runnable action) {
		iconButton(g, x, y, size, icon, color, hoverColor, null, action);
	}

	protected void iconButton(GuiGraphicsExtractor g, int x, int y, int size, int icon, int color, int hoverColor, @Nullable String hint, Runnable action) {
		boolean hover = hovered(x, y, size, size);
		if (hover && hint != null) tooltip(hint);
		float t = anim.to("ib:" + icon + ":" + x + ":" + y, hover);
		if (t > 0) Gfx.round(g, x, y, size, size, 4, ARGB.multiplyAlpha(0x1AFFFFFF, t));
		Gfx.icon(g, icon, size >= 16 ? 10 : 8, x + size / 2f, y + size / 2f, ARGB.srgbLerp(t, color, hoverColor));
		hit(x, y, size, size, action);
	}

	protected void toggleSwitch(GuiGraphicsExtractor g, String key, int x, float mid, boolean on) {
		float t = anim.to("tg:" + key, on ? 1f : 0f, 16f);
		// Round the radius once so the track and thumb share the row's centre at odd scales.
		int scale = Gfx.scale();
		float radius = Math.round(5.5f * scale) / (float) scale;
		Gfx.round(g, x, mid - radius, 20, radius * 2, radius, ARGB.srgbLerp(t, Theme.TRACK, Theme.ACCENT));
		Gfx.circle(g, x + radius + t * (20 - radius * 2), mid, 4, ARGB.srgbLerp(t, 0xFF8C8C9C, 0xFFFFFFFF));
	}

	/** Segmented control; returns its width. Calls pick with the chosen index. */
	protected int segmented(GuiGraphicsExtractor g, int x, int y, int h, String[] labels, int selected, java.util.function.IntConsumer pick) {
		int[] ws = new int[labels.length];
		int total = 2;
		for (int i = 0; i < labels.length; i++) {
			ws[i] = Math.round(Gfx.width(labels[i], Gfx.S, 7)) + 14;
			total += ws[i];
		}
		Gfx.round(g, x, y, total, h, 5, Theme.FIELD);
		int sx = x + 1;
		for (int i = 0; i < labels.length; i++) {
			boolean sel = i == selected;
			boolean hov = !sel && hovered(sx, y + 1, ws[i], h - 2);
			float t = anim.to("seg:" + labels[0] + ":" + i, sel ? 1f : hov ? 0.4f : 0f, 18f);
			if (t > 0.01f) Gfx.round(g, sx, y + 1, ws[i], h - 2, 4, ARGB.multiplyAlpha(sel ? Theme.CONTROL_HOVER : 0x14FFFFFF, Math.max(t, sel ? 1 : 0)));
			Gfx.textCenter(g, labels[i], Gfx.S, 7, sx + ws[i] / 2f, y + h / 2f, sel ? Theme.TEXT : ARGB.srgbLerp(t, Theme.TEXT_MUTED, Theme.TEXT_DIM));
			int idx = i;
			if (!sel) hit(sx, y + 1, ws[i], h - 2, () -> pick.accept(idx));
			sx += ws[i];
		}
		return total;
	}

	protected void checkbox(GuiGraphicsExtractor g, String key, int x, int y, boolean on) {
		float t = anim.to("cb:" + key, on ? 1f : 0f, 20f);
		Gfx.panel(g, x, y, 10, 10, 3, ARGB.srgbLerp(t, Theme.FIELD, Theme.ACCENT), ARGB.srgbLerp(t, 0x40FFFFFF, Theme.ACCENT));
		if (t > 0.05f) Gfx.icon(g, Icon.CHECK, 8, x + 5, y + 5, ARGB.multiplyAlpha(0xFFFFFFFF, t));
	}

	/** Text input. Click to focus; Enter runs {@link TextField#onEnter}. */
	protected void field(GuiGraphicsExtractor g, TextField f, int x, int y, int w, int h, String placeholder) {
		boolean focus = focused == f;
		float t = anim.to("fd:" + System.identityHashCode(f), focus);
		Gfx.panel(g, x, y, w, h, 5, Theme.FIELD, ARGB.srgbLerp(t, 0x22FFFFFF, Theme.ACCENT));
		float cy = y + h / 2f;
		if (f.value.isEmpty()) {
			Gfx.textMid(g, placeholder, Gfx.R, 8, x + 8, cy, Theme.TEXT_MUTED);
		}
		String shown = f.secret ? "•".repeat(f.value.length()) : f.value;
		float maxW = w - 18;
		while (!shown.isEmpty() && Gfx.width(shown, Gfx.R, 8) > maxW) shown = shown.substring(1);
		Gfx.textMid(g, shown, Gfx.R, 8, x + 8, cy, Theme.TEXT);
		if (focus && (System.currentTimeMillis() / 530) % 2 == 0) {
			float cx = x + 8 + (shown.isEmpty() ? 0 : Gfx.width(shown, Gfx.R, 8)) + 1;
			Gfx.rect(g, cx, cy - 4.5f, 1f / Gfx.scale() * Math.max(1, Gfx.scale() / 2), 9, Theme.ACCENT_HI);
		}
		hit(x, y, w, h, () -> focus(f));
	}

	// input

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		if (captured != null) return true;
		if (super.mouseClicked(event, doubleClick)) return true;
		boolean primary = event.button() == InputConstants.MOUSE_BUTTON_LEFT;
		if (!primary && event.button() != InputConstants.MOUSE_BUTTON_RIGHT) return false;
		updateUnits();
		double mx = Gfx.mouseX(ui), my = Gfx.mouseY(ui);
		TextField before = focused;
		for (int i = hits.size() - 1; i >= 0; i--) {
			Hit h = hits.get(i);
			if (h.contains(mx, my)) {
				// A modal or ordinary control on top must also block right-clicks through it.
				if (!primary && h.drag == null) return false;
				if (focused == before) focus(null);
				if (h.drag != null) {
					captured = h.drag;
					captureButton = event.button();
				} else h.action.run();
				if (!h.silent) {
					this.minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK.value(), 1.0F, 0.35F));
				}
				return true;
			}
		}
		if (primary) focus(null);
		return false;
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
		// The render pass reads the pointer every frame, including right-button drags.
		return captured != null || super.mouseDragged(event, dx, dy);
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		Drag target = captured;
		if (target == null) return super.mouseReleased(event);
		if (event.button() == captureButton) {
			captured = null;
			target.release(Gfx.mouseX(ui), Gfx.mouseY(ui));
		}
		return true;
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (event.key() == InputConstants.KEY_ESCAPE && cancelDrag()) return true;
		TextField f = focused;
		if (f != null) {
			int key = event.key();
			if (key == InputConstants.KEY_TAB && f.onTab != null) {
				f.onTab.run();
				return true;
			}
			if (key == InputConstants.KEY_BACKSPACE) {
				if (!f.value.isEmpty()) {
					f.value = event.hasControlDown() ? "" : f.value.substring(0, f.value.length() - 1);
					if (f.onChange != null) f.onChange.run();
				}
				return true;
			}
			if (key == InputConstants.KEY_RETURN || key == InputConstants.KEY_NUMPADENTER) {
				if (f.onEnter != null) f.onEnter.run();
				return true;
			}
			if (key == InputConstants.KEY_ESCAPE) {
				focus(null);
				return true;
			}
			if (event.isPaste()) {
				String before = f.value;
				for (int cp : this.minecraft.keyboardHandler.getClipboard().codePoints().toArray()) typeRaw(f, cp);
				if (!f.value.equals(before) && f.onChange != null) f.onChange.run();
				return true;
			}
			if (key != InputConstants.KEY_TAB) return true;
		}
		return super.keyPressed(event);
	}

	@Override
	public boolean charTyped(CharacterEvent event) {
		if (focused != null) {
			type(focused, event.codepoint());
			return true;
		}
		return super.charTyped(event);
	}

	private static void type(TextField f, int cp) {
		if (typeRaw(f, cp) && f.onChange != null) f.onChange.run();
	}

	private static boolean typeRaw(TextField f, int cp) {
		if (f.value.length() >= f.maxLength || !f.allowed.test(cp)) return false;
		f.value += Character.toString(cp);
		return true;
	}

	@Override
	public void onClose() {
		this.minecraft.gui.setScreen(parent);
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
