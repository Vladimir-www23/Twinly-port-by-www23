package dev.twinly.ui;

import org.lwjgl.util.freetype.FT_Face;

/**
 * Glyph loading for the Twinly font (Inter): light hinting (vertical only), see
 * {@code TrueTypeGlyphProviderMixin}. Measuring and rasterizing must use the same flags, or the
 * bitmap no longer matches the size reserved for it in the atlas.
 */
public final class FontHinting {
	/** FT_LOAD_TARGET_LIGHT */
	private static final int TARGET_LIGHT = 1 << 16;

	private FontHinting() {}

	public static boolean isInter(FT_Face face) {
		return "Inter".equals(face.family_nameString());
	}

	public static int flags(FT_Face face, int flags) {
		return isInter(face) ? flags | TARGET_LIGHT : flags;
	}
}
