import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.Locale;
import javax.imageio.ImageIO;

/** Compare signed on-minus-off responses at matching pixel coordinates. No registration or scaling. */
public final class CompareShaderEffect {
    private static final double[] LINEAR = new double[256];

    static {
        for (int i = 0; i < LINEAR.length; i++) {
            double s = i / 255.0;
            LINEAR[i] = s <= 0.04045 ? s / 12.92 : Math.pow((s + 0.055) / 1.055, 2.4);
        }
    }

    private static double luminance(int pixel) {
        return 0.2126 * LINEAR[(pixel >>> 16) & 255]
                + 0.7152 * LINEAR[(pixel >>> 8) & 255]
                + 0.0722 * LINEAR[pixel & 255];
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 9) {
            throw new IllegalArgumentException(
                    "x y width height iris-on metal-on iris-off metal-off iris-repeat");
        }
        int x = Integer.parseInt(args[0]);
        int y = Integer.parseInt(args[1]);
        int w = Integer.parseInt(args[2]);
        int h = Integer.parseInt(args[3]);
        int[][] region = new int[5][];
        int width = 0, height = 0;
        for (int i = 0; i < region.length; i++) {
            Path path = Path.of(args[4 + i]);
            BufferedImage image = ImageIO.read(path.toFile());
            if (image == null || !image.getColorModel().getColorSpace().isCS_sRGB()
                    || image.getColorModel().getComponentSize(0) != 8) {
                throw new IllegalArgumentException("Expected an 8-bit sRGB capture at " + path);
            }
            if (i == 0) {
                width = image.getWidth();
                height = image.getHeight();
            }
            if (width != image.getWidth() || height != image.getHeight()) {
                throw new IllegalArgumentException("Mismatched frame size at " + path);
            }
            if (x < 0 || y < 0 || w < 1 || h < 1 || x > width - w || y > height - h) {
                throw new IllegalArgumentException("Region outside the frame");
            }
            region[i] = image.getRGB(x, y, w, h, null, 0, w);
        }
        int n = region[0].length;
        double iris = 0, metal = 0, irisEnergy = 0, metalEnergy = 0, dot = 0;
        double effectError = 0, frameError = 0, repeatError = 0;
        for (int i = 0; i < n; i++) {
            double a = luminance(region[0][i]);
            double c = luminance(region[1][i]);
            double da = a - luminance(region[2][i]);
            double dc = c - luminance(region[3][i]);
            double dr = a - luminance(region[4][i]);
            iris += da;
            metal += dc;
            irisEnergy += da * da;
            metalEnergy += dc * dc;
            dot += da * dc;
            effectError += (da - dc) * (da - dc);
            frameError += (a - c) * (a - c);
            repeatError += dr * dr;
        }
        // Cosine is undefined for a completely absent response. Preserve NaN in that case.
        double cosine = dot / Math.sqrt(irisEnergy * metalEnergy);
        System.out.println("pixels,irisDelta,metalDelta,irisRMS,metalRMS,cosine,deltaRMSE,onRMSE,irisRepeatRMSE");
        System.out.printf(Locale.ROOT, "%d,%.7f,%.7f,%.7f,%.7f,%.7f,%.7f,%.7f,%.7f%n",
                n, iris / n, metal / n, Math.sqrt(irisEnergy / n), Math.sqrt(metalEnergy / n),
                cosine, Math.sqrt(effectError / n), Math.sqrt(frameError / n), Math.sqrt(repeatError / n));
    }
}
