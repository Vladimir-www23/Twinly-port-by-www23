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
	}
}
