package dev.twinly.ui;

import com.mojang.blaze3d.platform.NativeImage;
import java.io.IOException;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ARGB;
import org.joml.Vector2i;

/** The transparent mark is the shared mask for every in-game theme. */
public final class BrandIcon {
	private static final int TEXTURE_SIZE = 128;
	private static final Identifier ORIGINAL = Identifier.fromNamespaceAndPath("twinly", "icon_lime.png");
	// One reusable texture ID, including after edits or an arbitrary number of custom palettes.
	private static final Identifier DYNAMIC = Identifier.fromNamespaceAndPath("twinly", "dynamic/menu_logo");
	private static Identifier texture;
	private static int currentStart, currentEnd;

	private BrandIcon() {}

	public static void draw(GuiGraphicsExtractor graphics, int x, int y, int size) {
		draw(graphics, x, y, size, 0);
	}

	private static void draw(GuiGraphicsExtractor graphics, int x, int y, int size, int trim) {
		if (texture == null || currentStart != Theme.logoStart || currentEnd != Theme.logoEnd) {
			currentStart = Theme.logoStart;
			currentEnd = Theme.logoEnd;
			texture = createTexture(currentStart, currentEnd);
		}
		graphics.blit(RenderPipelines.GUI_TEXTURED, texture, x, y, trim, trim,
			size, size, TEXTURE_SIZE - trim * 2, TEXTURE_SIZE - trim * 2, TEXTURE_SIZE, TEXTURE_SIZE);
	}

	private static Identifier createTexture(int start, int end) {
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
						int gradient = ARGB.srgbLerp(blend, start, end);
						colored.setPixel(x, y, alpha == 0 ? 0 : (alpha << 24) | (gradient & 0xFFFFFF));
					}
				}
				Minecraft.getInstance().getTextureManager().register(DYNAMIC, new DynamicTexture(() -> "Twinly logo", colored));
				return DYNAMIC;
			}
		} catch (IOException exception) {
			return ORIGINAL;
		}
	}

	public static Button button(int x, int y, Component label, Runnable action) {
		return new IconButton(x, y, label, action);
	}

	// Anchor below and left of the pointer; at the screen edge, keep the tooltip on-screen.
	static Vector2i tooltipPosition(int width, int height, int x, int y, int textWidth, int textHeight) {
		int left = x - textWidth - 12;
		int top = y + 12;
		if (top + textHeight + 5 > height) top = y - textHeight - 12;
		return new Vector2i(Math.clamp(left, 5, Math.max(5, width - textWidth - 5)),
			Math.clamp(top, 5, Math.max(5, height - textHeight - 5)));
	}

	public static Button parkButton(int x, int y, Component label, Runnable action) {
		return new IconButton(x, y, label, action) {
			@Override
			protected void drawMark(GuiGraphicsExtractor graphics) {
				Gfx.icon(graphics, Icon.HOME, 16, getX() + 12, getY() + 12, Theme.ACCENT_HI);
			}
		};
	}

	private static class IconButton extends Button {
		private IconButton(int x, int y, Component label, Runnable action) {
			super(x, y, 24, 24, label, button -> action.run(), DEFAULT_NARRATION);
			setTooltip(Tooltip.create(label));
		}

		@Override
		protected void extractContents(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
			Gfx.round(graphics, getX(), getY(), getWidth(), getHeight(), 6, Theme.PANEL);
			drawMark(graphics);
		}

		protected void drawMark(GuiGraphicsExtractor graphics) {
			// Trim only transparent padding from the mask to fill 76% of the tile, not the hitbox.
			draw(graphics, getX() + 2, getY() + 2, 20, 4);
		}

		@Override
		protected void extractTooltipForNextRenderPass(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
			if (!isHovered()) {
				super.extractTooltipForNextRenderPass(graphics, mouseX, mouseY);
				return;
			}
			Minecraft mc = Minecraft.getInstance();
			graphics.setTooltipForNextFrame(mc.font, Tooltip.splitTooltip(mc, getMessage()),
				BrandIcon::tooltipPosition, mouseX, Math.max(mouseY, getY() + getHeight() - 4), false);
		}
	}
}
