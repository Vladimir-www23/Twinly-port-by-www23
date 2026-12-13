package dev.twinly.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.font.TrueTypeGlyphProvider;
import dev.twinly.ui.FontHinting;
import org.lwjgl.util.freetype.FT_Face;
import org.lwjgl.util.freetype.FT_GlyphSlot;
import org.lwjgl.util.freetype.FT_Vector;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/**
 * Small UI text with the Twinly font (Inter). Vanilla loads TTF glyphs with full hinting and takes
 * the hinted advance, rounded to whole pixels: at GUI scale 1-2 (7-16 px text) letters get
 * uneven gaps and squeezed shapes. For Inter: light hinting (vertical only, shapes keep their
 * width) and the exact advance, so a word is spaced as designed. Rasterizing uses the same
 * flags, see {@code NativeImageMixin}.
 */
@Mixin(TrueTypeGlyphProvider.class)
public abstract class TrueTypeGlyphProviderMixin {
	@ModifyArg(method = "loadGlyph", at = @At(value = "INVOKE", target = "Lorg/lwjgl/util/freetype/FreeType;FT_Load_Glyph(Lorg/lwjgl/util/freetype/FT_Face;II)I"), index = 2)
	private int twinly$lightHinting(int flags, @Local(argsOnly = true) FT_Face face) {
		return FontHinting.flags(face, flags);
	}

	@WrapOperation(method = "loadGlyph", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/font/providers/FreeTypeUtil;x(Lorg/lwjgl/util/freetype/FT_Vector;)F"))
	private float twinly$exactAdvance(FT_Vector advance, Operation<Float> original, @Local(argsOnly = true) FT_Face face) {
		FT_GlyphSlot slot = face.glyph();
		if (slot == null || !FontHinting.isInter(face)) return original.call(advance);
		return slot.linearHoriAdvance() / 65536f;
	}
}
