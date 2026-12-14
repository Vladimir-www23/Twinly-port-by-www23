import java.awt.AlphaComposite;
import java.awt.Color;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import javax.imageio.ImageIO;

/**
 * Build the Mod Menu mark and its alpha mask from the upstream 128px Twinly icon.
 * Run with `java tools/BuildIcon.java` at project root. The result is checked in
 * so a normal build does not require AWT tooling.
 */
class BuildIcon {
	public static void main(String[] args) throws Exception {
		Path assets = Path.of("src/main/resources/assets/twinly");
		BufferedImage original = ImageIO.read(assets.resolve("icon.png").toFile());
		int size = original.getWidth();
		if (size != 128 || original.getHeight() != size) throw new IllegalStateException("Unexpected icon size");
		BufferedImage logo = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
		// The original is opaque. Its blue channel cleanly separates the blue-violet
		// figures from the dark background while retaining anti-aliased edges.
		int dark = original.getRGB(0, 0) & 255;
		int filled = 0;
		for (int y = 0; y < size; y++) {
			for (int x = 0; x < size; x++) {
				int blue = original.getRGB(x, y) & 255;
				int alpha = Math.clamp((blue - dark) * 255 / (235 - dark), 0, 255);
				if (alpha == 255) filled++;
				float f = (0.8f * x + 0.2f * y) / (size - 1);
				int red = Math.round(24 + 171 * f);
				int green = Math.round(165 + 90 * f);
				int b = Math.round(98 - 34 * f);
				logo.setRGB(x, y, alpha == 0 ? 0 : alpha << 24 | red << 16 | green << 8 | b);
			}
		}
		// A flat rectangle or an invisible icon should not be shipped.
		if (filled < 4000 || filled > 10000) throw new IllegalStateException("Invalid silhouette: " + filled);
		ImageIO.write(logo, "png", assets.resolve("icon_lime.png").toFile());

		// Mod Menu has no live theme context. Use Theme.Palette.GREEN with BrandIcon's
		// proportions: a 20-unit glyph centered in a 24-unit tile of corner radius 6.
		BufferedImage mark = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
		BufferedImage tile = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
		for (int y = 0; y < size; y++) {
			for (int x = 0; x < size; x++) {
				float f = (0.8f * x + 0.2f * y) / (size - 1);
				int r = (int) (29 + 140 * f), g = (int) (129 + 110 * f), b = (int) (115 - 3 * f);
				mark.setRGB(x, y, (logo.getRGB(x, y) & 0xFF000000) | r << 16 | g << 8 | b);
			}
		}
		var canvas = tile.createGraphics();
		try {
			canvas.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
			canvas.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
			canvas.setComposite(AlphaComposite.Src);
			canvas.setColor(new Color(0xF50D1B17, true));
			canvas.fillRoundRect(0, 0, size, size, size / 2, size / 2);
			canvas.setComposite(AlphaComposite.SrcOver);
			canvas.translate(size / 12.0, size / 12.0);
			canvas.scale(20.0 / 24, 20.0 / 24);
			canvas.drawImage(mark, 0, 0, size, size, 4, 4, size - 4, size - 4, null);
		} finally {
			canvas.dispose();
		}
		ImageIO.write(tile, "png", assets.resolve("icon_menu.png").toFile());
	}
}
