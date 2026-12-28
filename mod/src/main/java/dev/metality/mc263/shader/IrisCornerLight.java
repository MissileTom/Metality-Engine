package dev.metality.mc263.shader;

/** Smooth light coordinates for legacy shader terrain, in packed UV2 units. */
public final class IrisCornerLight {
    private IrisCornerLight() {}

    public static int blend(int a, int b, int c, int d) {
        int block = average(a & 255, b & 255, c & 255, d & 255);
        int sky = average(a >>> 16 & 255, b >>> 16 & 255, c >>> 16 & 255, d >>> 16 & 255);
        return block | (sky << 16);
    }

    private static int average(int a, int b, int c, int d) {
        // At the edge of a lit region Sodium fills missing samples independently
        // for sky and block light. Preserve quarter-level precision for interpolation.
        int sum = a + b + c + d;
        if (sum == 0 || (a != 0 && b != 0 && c != 0 && d != 0)) return sum >>> 2;

        int floor = Math.min(Math.min(positiveOrMax(a), positiveOrMax(b)),
                Math.min(positiveOrMax(c), positiveOrMax(d)));
        int missing = (a == 0 ? 1 : 0) + (b == 0 ? 1 : 0)
                + (c == 0 ? 1 : 0) + (d == 0 ? 1 : 0);
        return (sum + floor * missing) >>> 2;
    }

    private static int positiveOrMax(int value) {
        return value == 0 ? 256 : value;
    }
}
