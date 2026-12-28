import java.awt.image.BufferedImage;
import java.nio.file.Path;
import javax.imageio.ImageIO;

/** Sparse streak diagnostic for the open sky in the 26.4.1 shore fixture. */
public final class MeasureRainTint {
    private static int green(int rgb) {
        return (rgb >>> 8) & 255;
    }

    public static void main(String[] paths) throws Exception {
        if (paths.length == 0) throw new IllegalArgumentException("Supply shore capture PNGs");
        System.out.println("frame,area,bright,dark,brightNeutral");
        for (String path : paths) {
            BufferedImage image = ImageIO.read(Path.of(path).toFile());
            if (image == null || image.getWidth() != 2560 || image.getHeight() != 1440
                    || !image.getColorModel().getColorSpace().isCS_sRGB()
                    || image.getColorModel().getComponentSize(0) != 8) {
                throw new IllegalArgumentException("Expected a 2560 by 1440 8-bit sRGB frame");
            }
            int bright = 0, dark = 0, neutral = 0;
            for (int y = 90; y < 450; y++) {
                for (int x = 160; x < 2400; x++) {
                    int pixel = image.getRGB(x, y);
                    int left = green(image.getRGB(x - 12, y));
                    int right = green(image.getRGB(x + 12, y));
                    if (green(pixel) > Math.max(left, right) + 20) {
                        bright++;
                        if (Math.abs(((pixel >>> 16) & 255) - (pixel & 255)) < 24) neutral++;
                    }
                    if (green(pixel) < Math.min(left, right) - 20) dark++;
                }
            }
            System.out.printf("\"%s\",%d,%d,%d,%d%n", path.replace("\"", "\"\""),
                    2240 * 360, bright, dark, neutral);
        }
    }
}
