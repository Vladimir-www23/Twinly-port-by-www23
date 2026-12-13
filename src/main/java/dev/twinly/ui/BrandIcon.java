package dev.twinly.ui;

import com.mojang.blaze3d.platform.NativeImage;
import java.io.IOException;
import java.util.EnumMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ARGB;

/** The transparent Mod Menu mark is also the mask for every in-game theme. */
public final class BrandIcon {
	private static final int TEXTURE_SIZE = 128;
	private static final Identifier ORIGINAL = Identifier.fromNamespaceAndPath("twinly", "icon_lime.png");
	private static final Map<Theme.Palette, Identifier> ASSETS = new EnumMap<>(Theme.Palette.class);

	private BrandIcon() {}

	public static void draw(GuiGraphicsExtractor graphics, int x, int y, int size) {
		Identifier texture = ASSETS.computeIfAbsent(Theme.palette(), BrandIcon::createTexture);
		graphics.blit(RenderPipelines.GUI_TEXTURED, texture, x, y, 0, 0,
			size, size, TEXTURE_SIZE, TEXTURE_SIZE, TEXTURE_SIZE, TEXTURE_SIZE);
	}

	private static Identifier createTexture(Theme.Palette palette) {
		try (var input = BrandIcon.class.getResourceAsStream("/assets/twinly/icon_lime.png")) {
			if (input == null) return ORIGINAL;
			try (NativeImage source = NativeImage.read(input)) {
				// The original icon has a fully opaque background. Only the lime asset contains a cutout.
				if (ARGB.alpha(source.getPixel(0, 0)) != 0) return ORIGINAL;
				NativeImage colored = new NativeImage(source.getWidth(), source.getHeight(), false);
				for (int y = 0; y < source.getHeight(); y++) {
					for (int x = 0; x < source.getWidth(); x++) {
						int alpha = ARGB.alpha(source.getPixel(x, y));
						float blend = Math.clamp((0.8f * x + 0.2f * y) / (source.getWidth() - 1), 0, 1);
						int gradient = ARGB.srgbLerp(blend, palette.logoStart, palette.logoEnd);
						colored.setPixel(x, y, alpha == 0 ? 0 : (alpha << 24) | (gradient & 0xFFFFFF));
					}
				}
				Identifier id = Identifier.fromNamespaceAndPath("twinly", "dynamic/logo_" + palette.ordinal());
				Minecraft.getInstance().getTextureManager().register(id, new DynamicTexture(() -> "Twinly logo", colored));
				return id;
			}
		} catch (IOException exception) {
			return ORIGINAL;
		}
	}

	public static Button button(int x, int y, Component label, Runnable action) {
		return new IconButton(x, y, label, action);
	}

	private static final class IconButton extends Button {
		private IconButton(int x, int y, Component label, Runnable action) {
			super(x, y, 24, 24, label, button -> action.run(), DEFAULT_NARRATION);
			setTooltip(Tooltip.create(label));
		}

		@Override
		protected void extractContents(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
			if (isHoveredOrFocused()) {
				graphics.fill(getX(), getY(), getX() + getWidth(), getY() + getHeight(), Theme.ACCENT_SOFT);
			}
			draw(graphics, getX() + 2, getY() + 2, 20);
		}
	}
}
