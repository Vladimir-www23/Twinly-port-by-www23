package dev.twinly.ui;

import com.mojang.blaze3d.font.GlyphBitmap;
import com.mojang.blaze3d.font.GlyphInfo;
import com.mojang.blaze3d.font.UnbakedGlyph;
import dev.twinly.UiScale;
import java.lang.reflect.Proxy;
import net.minecraft.client.gui.font.glyphs.BakedGlyph;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ResourceManager;

/** Grid and native glyph resolution checks, runnable without a display or Minecraft client. */
public final class PixelTextTest {
	public static void main(String[] args) throws Exception {
		String sample = "\u0410\u043a\u043a\u0430\u0443\u043d\u0442\u044b \u0401\u0436 \u0439\u0429\u0446\u0443\u0434\u0424 / Twinly 1.4.0";
		if (!sample.codePoints().allMatch(InterCoverage::contains) || InterCoverage.contains(0x4e00))
			throw new AssertionError("Cyrillic and fallback runs");
		checkRuns(sample);
		checkRaster(sample);
		int checked = 0;
		for (int[] screen : new int[][] { { 854, 480, 2 }, { 1365, 767, 3 }, { 1920, 1080, 3 },
				{ 2560, 1440, 4 }, { 3840, 2160, 6 } }) {
			int gui = screen[2];
			UiScale limits = UiScale.fit(screen[0], screen[1], 320, 240, gui);
			for (int percent = 1; percent <= 100; percent++) {
				float pixels = limits.pixels(percent) / gui * gui;
				for (float origin : new float[] { 0f, -8.25f, 13.67f }) {
					for (float x : new float[] { -6.75f, 0f, 17.5f, 143.271f, 298.416f }) {
						float snapped = PixelText.snap(x, pixels, origin);
						float physical = snapped * pixels + origin;
						if (Math.abs(physical - Math.round(x * pixels + origin)) > .0005f)
							throw new AssertionError("Fractional pixel: " + physical);
						if (pixels == Math.round(pixels) && origin == 0f
								&& snapped != Math.round(x * pixels) / pixels)
							throw new AssertionError("Integer scale changed");
						checked++;
					}
				}
			}
		}
		System.out.println("PixelText: " + checked + " transformed positions; Cyrillic and fallback passed.");
	}

	private static void checkRuns(String sample) {
		var font = Style.EMPTY.withFont(new FontDescription.Resource(Identifier.fromNamespaceAndPath("twinly", "r7_1")));
		String custom = sample + Character.toString(0x1f850);
		String fallback = Character.toString(0x1f431) + "\u4e00";
		for (String label : new String[] {"", custom}) {
			var plain = Gfx.styledText(label, font);
			if (!plain.getSiblings().isEmpty() || !plain.getStyle().equals(font) || !plain.getString().equals(label)
					|| plain == Gfx.styledText(label, font)) throw new AssertionError("Unexpected or shared literal");
		}
		String mixed = fallback + custom + fallback;
		var text = Gfx.styledText(mixed, font);
		var parts = text.getSiblings();
		if (!text.getString().equals(mixed) || parts.size() != 3 || !parts.get(0).getStyle().isEmpty()
				|| !parts.get(1).getStyle().equals(font) || !parts.get(1).getString().equals(custom)
				|| !parts.get(2).getStyle().isEmpty()) throw new AssertionError("Fallback split or style mismatch");
		if (InterCoverage.contains(-1) || InterCoverage.contains(0x110000)) throw new AssertionError("Invalid code point");
	}

	// Use the same loader as the client, but intercept the emitted glyphs before the GPU upload.
	private static void checkRaster(String sample) throws Exception {
		ResourceManager assets = (ResourceManager) Proxy.newProxyInstance(
			PixelTextTest.class.getClassLoader(), new Class<?>[] { ResourceManager.class }, (proxy, method, args) -> {
				if (!method.getName().equals("open")) throw new AssertionError(method.getName());
				Identifier id = (Identifier) args[0];
				return PixelTextTest.class.getResourceAsStream("/assets/" + id.getNamespace() + "/" + id.getPath());
			});
		int total = 0;
		int historicalErrors = 0;
		for (var face : Gfx.Face.values()) {
			boolean icons = face == Gfx.Face.CODICON;
			String glyphs = icons ? "\uea60\uea76\ueb51\ueb99\ueb01\uec0f\ueaa5" : sample;
			for (int size : icons ? new int[] { 8, 10, 12 } : new int[] { 7, 8, 10, 13 }) {
				for (float pixels : new float[] { 1, 1.125f, 1.5f, 1.75f, 2, 2.59f, 3, 3.375f, 4.5f, 6, 8.5f }) {
					try (var provider = PixelText.load(assets, face, size, pixels)) {
						for (int cp : glyphs.codePoints().filter(c -> c != ' ').distinct().toArray()) {
							UnbakedGlyph glyph = provider.getGlyph(cp);
							if (glyph == null) throw new AssertionError("Missing glyph " + cp);
							glyph.bake(new UnbakedGlyph.Stitcher() {
								@Override public BakedGlyph stitch(GlyphInfo info, GlyphBitmap bitmap) {
									float w = (bitmap.getRight() - bitmap.getLeft()) * pixels;
									float h = (bitmap.getBottom() - bitmap.getTop()) * pixels;
									if (w < .9f || h < .9f || Math.abs(w - bitmap.getPixelWidth()) > .001f
											|| Math.abs(h - bitmap.getPixelHeight()) > .001f)
										throw new AssertionError("Resampled " + cp + " at " + pixels + " px/unit");
									return null;
								}
								@Override public BakedGlyph getMissing() {
									throw new AssertionError("Missing " + cp);
								}
							});
							total++;
							if (pixels != Math.min(6, Math.round(pixels))) historicalErrors++;
						}
					}
				}
			}
		}
		System.out.println("PixelText: " + total + " native Inter + Codicon glyph boxes, " + historicalErrors
			+ " at non-native scales for the old atlas.");
	}
}
