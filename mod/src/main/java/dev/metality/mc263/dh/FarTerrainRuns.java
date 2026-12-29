package dev.metality.mc263.dh;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import org.joml.Matrix4fc;

/**
 * Splits one Distant Horizons buffer into runs of faces that share a direction and lie close together, so a frame can
 * skip runs that point away from the camera or lie off screen. The GPU would drop those faces too, but only after it
 * has shaded their corners, and DH draws about a million corners a frame.
 *
 * <p>DH already writes a buffer one direction at a time, and its index buffer lists six indices a quad in quad order.
 */
final class FarTerrainRuns {
    /** Small enough to follow the edge of the screen, large enough to keep draws few. */
    static final int MAX_QUADS = 256;

    private static final int VERTEX_BYTES = 24;
    private static final int ANY = 6;
    /** DH shifts corners by up to a block's fraction, and floats round far from the camera. */
    private static final float SLACK = 1f;
    private static final int BOX = 6;
    /** Steeper than this and a face counts as having no direction. DH tilts tops by a sixteenth or two. */
    private static final float MAX_TILT = 0.25f;

    private int count;
    private int[] first = new int[16];
    private byte[] direction = new byte[16];
    /** minX, minY, minZ, maxX, maxY, maxZ of each run, in blocks from the LOD's corner. */
    private float[] box = new float[16 * BOX];
    /** The steepest tilt in each run, in blocks along the axis for each block across it. */
    private float[] tilt = new float[16];
    private int quads;

    private FarTerrainRuns() {}

    /** The side planes of the screen, from the matrix that places far terrain (camera at the origin). */
    static final class View {
        private final float[] planes = new float[16];

        View(Matrix4fc m) {
            // Two percent wider than the screen: packs shift the picture by up to a pixel for anti-aliasing.
            float wide = 1.02f;
            for (int i = 0; i < 4; ++i) {
                float sign = (i & 1) == 0 ? 1f : -1f;
                int row = i >> 1;
                for (int c = 0; c < 4; ++c) planes[i * 4 + c] = m.get(c, 3) * wide + sign * m.get(c, row);
            }
        }

        boolean mayShow(float x0, float y0, float z0, float x1, float y1, float z1) {
            for (int p = 0; p < 16; p += 4) {
                float a = planes[p], b = planes[p + 1], c = planes[p + 2];
                if (a * (a > 0 ? x1 : x0) + b * (b > 0 ? y1 : y0) + c * (c > 0 ? z1 : z0) + planes[p + 3] < 0) return false;
            }
            return true;
        }
    }

    static FarTerrainRuns scan(ByteBuffer data, int vertexCount) {
        var runs = new FarTerrainRuns();
        var in = data.duplicate().order(ByteOrder.LITTLE_ENDIAN);
        int base = data.position();
        float[] q = new float[BOX + 1];
        runs.quads = vertexCount / 4;
        for (int i = 0; i < runs.quads; ++i) {
            int at = base + i * 4 * VERTEX_BYTES;
            int facing = readQuad(in, at, q);
            int r = runs.count - 1;
            if (r < 0 || runs.direction[r] != facing || i - runs.first[r] >= MAX_QUADS) {
                r = runs.start(i, facing);
                runs.tilt[r] = q[BOX];
                System.arraycopy(q, 0, runs.box, r * BOX, BOX);
            } else {
                runs.tilt[r] = Math.max(runs.tilt[r], q[BOX]);
                for (int k = 0; k < 3; ++k) {
                    runs.box[r * BOX + k] = Math.min(runs.box[r * BOX + k], q[k]);
                    runs.box[r * BOX + 3 + k] = Math.max(runs.box[r * BOX + 3 + k], q[3 + k]);
                }
            }
        }
        return runs;
    }

    private int start(int quad, int facing) {
        if (count == first.length) {
            first = Arrays.copyOf(first, count * 2);
            direction = Arrays.copyOf(direction, count * 2);
            box = Arrays.copyOf(box, count * 2 * BOX);
            tilt = Arrays.copyOf(tilt, count * 2);
        }
        first[count] = quad;
        direction[count] = (byte) facing;
        return count++;
    }

    /** Fills the quad's box and tilt, and returns its direction, or {@link #ANY} when it has none to rely on. */
    private static int readQuad(ByteBuffer in, int at, float[] q) {
        q[BOX] = 0f;
        Arrays.fill(q, 0, 3, Float.POSITIVE_INFINITY);
        Arrays.fill(q, 3, 6, Float.NEGATIVE_INFINITY);
        boolean free = false;
        for (int v = 0; v < 4; ++v) {
            int p = at + v * VERTEX_BYTES;
            boolean model = (in.get(p + 19) & 1) != 0;
            // The shader reads a free normal from the same two fields: textured block faces have a corner offset.
            free |= model && in.get(p + 7) == 0;
            for (int k = 0; k < 3; ++k) {
                int whole = in.getShort(p + k * 2) & 0xFFFF;
                // As the vertex shader decodes it: model corners may lie below the LOD's own corner.
                if (model && whole > 32767) whole -= 65536;
                float value = whole + (in.get(p + 16 + k) & 0xFF) / 256f;
                q[k] = Math.min(q[k], value);
                q[3 + k] = Math.max(q[3 + k], value);
            }
        }
        int facing = in.get(at + 13) & 0xFF;
        if (free || facing >= ANY) return ANY;
        int axis = facing < 2 ? 1 : facing < 4 ? 2 : 0;
        int across = (axis + 1) % 3, along = (axis + 2) % 3;
        float drop = q[3 + axis] - q[axis];
        if (drop > 0f) q[BOX] = drop / (q[3 + across] - q[across]) + drop / (q[3 + along] - q[along]);
        return q[BOX] <= MAX_TILT ? facing : ANY;
    }

    private static float reach(float at, float low, float high) {
        return Math.max(Math.abs(at - low), Math.abs(at - high));
    }

    int maxRanges() {
        return count;
    }

    /**
     * Writes the quads to draw as pairs of first quad and quad count, and returns the number of pairs.
     *
     * @param x the camera, in blocks from the LOD's corner
     */
    int visible(float x, float y, float z, View view, int[] out) {
        int ranges = 0;
        for (int r = 0; r < count; ++r) {
            int b = r * BOX;
            // A tilted face's plane moves away from its box with distance, so allow for that.
            float slack = SLACK;
            if (tilt[r] > 0f) {
                slack += tilt[r] * (reach(x, box[b], box[b + 3]) + reach(y, box[b + 1], box[b + 4]) + reach(z, box[b + 2], box[b + 5]));
            }
            boolean faces = switch (direction[r]) {
                case 0 -> y < box[b + 4] + slack;
                case 1 -> y > box[b + 1] - slack;
                case 2 -> z < box[b + 5] + slack;
                case 3 -> z > box[b + 2] - slack;
                case 4 -> x < box[b + 3] + slack;
                case 5 -> x > box[b] - slack;
                default -> true;
            };
            if (!faces || !view.mayShow(box[b] - SLACK - x, box[b + 1] - SLACK - y, box[b + 2] - SLACK - z,
                    box[b + 3] + SLACK - x, box[b + 4] + SLACK - y, box[b + 5] + SLACK - z)) continue;
            int end = r + 1 < count ? first[r + 1] : quads;
            if (ranges > 0 && out[ranges * 2 - 2] + out[ranges * 2 - 1] == first[r]) {
                out[ranges * 2 - 1] = end - out[ranges * 2 - 2];
            } else {
                out[ranges * 2] = first[r];
                out[ranges * 2 + 1] = end - first[r];
                ++ranges;
            }
        }
        return ranges;
    }
}
