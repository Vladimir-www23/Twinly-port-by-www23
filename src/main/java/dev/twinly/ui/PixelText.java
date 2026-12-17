package dev.twinly.ui;

import com.mojang.blaze3d.font.GlyphBitmap;
import com.mojang.blaze3d.font.GlyphInfo;
import com.mojang.blaze3d.font.GlyphProvider;
import com.mojang.blaze3d.font.UnbakedGlyph;
import java.io.IOException;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GlyphSource;
import net.minecraft.client.gui.font.GlyphStitcher;
import net.minecraft.client.gui.font.TextRenderable;
import net.minecraft.client.gui.font.glyphs.BakedGlyph;
import net.minecraft.client.gui.font.glyphs.EffectGlyph;
import net.minecraft.client.gui.font.providers.TrueTypeGlyphProviderDefinition;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.RandomSource;

/**
 * Fractional zoom needs its own Inter and Codicon bitmaps. Stretching the nearest integer atlas with NEAREST
 * skips or duplicates whole rows of pixels. Leave all measuring, line breaks and fallback runs
 * to the original font. Only substitute the image of a glyph; do not round advances cumulatively.
 */
final class PixelText implements Font.Provider, GlyphSource, UnbakedGlyph.Stitcher, AutoCloseable {
	private record Key(FontDescription id, float pixels) {}

	private static final class Cache {
		static final LinkedHashMap<Key, PixelText> fonts = new LinkedHashMap<>(32, .75f, true);
		static int serial;

		static {
			// Text extraction is deferred. Never retire a page while building a frame.
			ClientTickEvents.START_CLIENT_TICK.register(mc -> {
				while (fonts.size() > 24) fonts.pollFirstEntry().getValue().close();
				fonts.values().removeIf(entry -> {
					if (entry.current(mc.font.provider)) return false;
					entry.close(); // Resource pack reload replaced the underlying font set.
					return true;
				});
			});
			ClientLifecycleEvents.CLIENT_STOPPING.register(mc -> {
				fonts.values().forEach(PixelText::close);
				fonts.clear();
			});
		}
	}

	private final Key key;
	private final Font.Provider vanilla;
	private final GlyphSource original;
	private final GlyphProvider ttf;
	private final GlyphStitcher sheets;
	private final Font font;
	private final Map<Integer, BakedGlyph> glyphs = new HashMap<>();

	/** Snap after the pose transform, including fractional translations from scrolling. */
	static float snap(float local, float pixels, float origin) {
		return (Math.round(local * pixels + origin) - origin) / pixels;
	}

	static Font forScale(Gfx.Face face, int size, float pixels) {
		Minecraft mc = Minecraft.getInstance();
		// The bundled integer atlases already render one texel per pixel.
		if (Math.abs(pixels - Math.min(6, Gfx.scale())) < .0001f || pixels * size > 192f) return mc.font;
		Key key = new Key(Gfx.font(face, size), pixels);
		PixelText entry = Cache.fonts.computeIfAbsent(key, k -> new PixelText(mc, k, face, size));
		// A pack reload can replace and close the font set between two client ticks.
		// Use the live font for that frame. Retire the old page at tick start, never
		// during extraction while other deferred text may still reference its textures.
		return entry.current(mc.font.provider) ? entry.font : mc.font;
	}

	private boolean current(Font.Provider provider) {
		return vanilla == provider && original == provider.glyphs(key.id);
	}

	private PixelText(Minecraft mc, Key key, Gfx.Face face, int size) {
		this.key = key;
		vanilla = mc.font.provider;
		original = vanilla.glyphs(key.id);
		GlyphProvider provider;
		try {
			provider = load(mc.getResourceManager(), face, size, key.pixels);
		} catch (IOException | RuntimeException e) {
			// Missing or invalid pack resource: use the normal Minecraft fallback until reload.
			provider = null;
		}
		ttf = provider;
		sheets = new GlyphStitcher(mc.getTextureManager(),
			Identifier.fromNamespaceAndPath("twinly", "text/zoom_" + Cache.serial++));
		font = ttf == null ? mc.font : new Font(this);
	}

	static GlyphProvider load(ResourceManager assets, Gfx.Face face, int size, float pixels) throws IOException {
		String file = face.file;
		var def = new TrueTypeGlyphProviderDefinition(Identifier.fromNamespaceAndPath("twinly", file),
			size, pixels, TrueTypeGlyphProviderDefinition.Shift.NONE, "");
		return def.unpack().left().orElseThrow().load(assets);
	}

	@Override public GlyphSource glyphs(FontDescription id) {
		return key.id.equals(id) ? this : vanilla.glyphs(id);
	}

	@Override public EffectGlyph effect() {
		return vanilla.effect();
	}

	@Override public BakedGlyph getRandomGlyph(RandomSource random, int width) {
		return original.getRandomGlyph(random, width);
	}

	@Override public BakedGlyph getGlyph(int codepoint) {
		return glyphs.computeIfAbsent(codepoint, cp -> {
			BakedGlyph layout = original.getGlyph(cp);
			UnbakedGlyph fresh = ttf.getGlyph(cp);
			if (fresh == null) return layout;
			return new Aligned(layout.info(), fresh.bake(this), key.pixels);
		});
	}

	private record Aligned(GlyphInfo info, BakedGlyph raster, float pixels) implements BakedGlyph {
		@Override public TextRenderable.Styled createGlyph(float x, float y, int color, int shadow,
				Style style, float boldOffset, float shadowOffset) {
			return raster.createGlyph(snap(x, pixels, 0), y, color, shadow, style, boldOffset, shadowOffset);
		}
	}

	@Override public BakedGlyph stitch(GlyphInfo info, GlyphBitmap bitmap) {
		BakedGlyph baked = sheets.stitch(info, bitmap);
		return baked != null ? baked : getMissing();
	}

	@Override public BakedGlyph getMissing() {
		return original.getGlyph(0xfffd);
	}

	@Override public void close() {
		sheets.close();
		if (ttf != null) ttf.close();
	}
}
