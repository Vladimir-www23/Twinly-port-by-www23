package dev.twinly.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.platform.NativeImage;
import dev.twinly.ui.FontHinting;
import org.lwjgl.util.freetype.FT_Face;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** Rasterizes Inter glyphs with the flags they were measured with (TrueTypeGlyphProviderMixin). */
@Mixin(NativeImage.class)
public abstract class NativeImageMixin {
	@ModifyArg(method = "copyFromFont", at = @At(value = "INVOKE", target = "Lorg/lwjgl/util/freetype/FreeType;FT_Load_Glyph(Lorg/lwjgl/util/freetype/FT_Face;II)I"), index = 2)
	private int twinly$lightHinting(int flags, @Local(argsOnly = true) FT_Face face) {
		return FontHinting.flags(face, flags);
	}
}
