package dev.metality.mc263.dh;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.Random;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.junit.jupiter.api.Test;

final class FarTerrainRunsTest {
    private static final int DOWN = 0, UP = 1, NORTH = 2, SOUTH = 3, WEST = 4, EAST = 5;
    private static final Matrix4f EVERYWHERE = new Matrix4f().zero().m33(1f);

    @Test
    void facesTurnedAwayFromTheCameraAreLeftOut() {
        var runs = scan(face(UP, 10, 60, 10, 4), face(NORTH, 10, 60, 10, 4), face(EAST, 10, 60, 10, 4));
        assertArrayEquals(new int[] {0, 2}, visible(runs, 5, 100, -50, EVERYWHERE), "above and north: top and north");
        assertArrayEquals(new int[] {2, 1}, visible(runs, 100, 0, 50, EVERYWHERE), "below and south-east: east only");
    }

    @Test
    void aFaceOnTheCameraPlaneIsKept() {
        var runs = scan(face(UP, 0, 60, 0, 4));
        assertEquals(2, visible(runs, 0, 60, 0, EVERYWHERE).length);
        assertEquals(2, visible(runs, 0, 59.5f, 0, EVERYWHERE).length, "DH may lift a face by a fraction of a block");
        assertEquals(0, visible(runs, 0, 58, 0, EVERYWHERE).length);
    }

    @Test
    void modelFacesAreNeverLeftOutByDirection() {
        byte[] plant = face(DOWN, 10, 60, 10, 4);
        for (int v = 0; v < 4; ++v) plant[v * 24 + 19] = 1; // free normal, as DH writes plants
        assertEquals(2, visible(scan(plant), 0, 200, 0, EVERYWHERE).length);
    }

    /** DH marks a textured block face as it marks a plant, but only block faces have the tiny corner offset. */
    @Test
    void texturedBlockFacesStillHaveADirection() {
        byte[] block = face(DOWN, 10, 60, 10, 4);
        for (int v = 0; v < 4; ++v) {
            block[v * 24 + 7] = 0b010001;
            block[v * 24 + 19] = 1;
        }
        assertEquals(0, visible(scan(block), 0, 200, 0, EVERYWHERE).length);
        assertEquals(2, visible(scan(block), 0, 0, 0, EVERYWHERE).length);
    }

    @Test
    void aFaceThatIsNotFlatOnItsAxisIsNeverLeftOutByDirection() {
        byte[] sloped = face(DOWN, 10, 60, 10, 4);
        sloped[2] = 70;
        assertEquals(2, visible(scan(sloped), 0, 200, 0, EVERYWHERE).length);
    }

    /** DH lowers the corners of a top face by sixteenths to follow the ground, so from far away its underside plane shifts. */
    @Test
    void aSlightlyTiltedTopIsSkippedOnlyWhenItsPlaneIsSafelyAbove() {
        byte[] top = face(UP, 0, 60, 0, 32);
        for (int v = 0; v < 2; ++v) top[v * 24 + 17] = (byte) 240;
        for (int v = 0; v < 4; ++v) top[v * 24 + 2] = (byte) (v < 2 ? 59 : 60);
        assertEquals(0, visible(scan(top), 16, 40, 16, EVERYWHERE).length, "well below");
        assertEquals(2, visible(scan(top), 16, 100, 16, EVERYWHERE).length, "above");
        assertEquals(2, visible(scan(top), 16, 57, 4000, EVERYWHERE).length, "below, but on the upper side of the tilt");
    }

    @Test
    void neighbouringRunsBecomeOneDraw() {
        byte[][] faces = new byte[FarTerrainRuns.MAX_QUADS * 3][];
        Arrays.setAll(faces, i -> face(UP, i % 60, 60, i / 60, 1));
        assertArrayEquals(new int[] {0, faces.length}, visible(scan(faces), 0, 100, 0, EVERYWHERE));
    }

    /** The rule that matters: whatever is skipped could not have put a pixel on the screen. */
    @Test
    void nothingThatCouldBeSeenIsEverSkipped() {
        var random = new Random(7);
        int skipped = 0, total = 0;
        for (int round = 0; round < 200; ++round) {
            byte[][] faces = new byte[1500][];
            for (int i = 0; i < faces.length; ++i) {
                faces[i] = face(i / 250, random.nextInt(500), random.nextInt(300), random.nextInt(500), 1 + random.nextInt(16));
            }
            var camera = new Vector3f(random.nextFloat() * 900 - 200, random.nextFloat() * 400 - 50, random.nextFloat() * 900 - 200);
            var matrix = new Matrix4f().perspective(1.2f, 1.7f, 0.1f, 4000f)
                    .rotateX(random.nextFloat() * 2 - 1).rotateY(random.nextFloat() * 6.28f);
            var drawn = new boolean[faces.length];
            int[] ranges = visible(scan(faces), camera.x, camera.y, camera.z, matrix);
            for (int r = 0; r < ranges.length; r += 2) Arrays.fill(drawn, ranges[r], ranges[r] + ranges[r + 1], true);
            for (int i = 0; i < faces.length; ++i) {
                ++total;
                if (drawn[i]) continue;
                ++skipped;
                assertTrue(turnedAway(faces[i], camera) || outside(faces[i], camera, matrix), "face " + i + " in round " + round);
            }
        }
        assertTrue(skipped > total / 4, "skipped only " + skipped + " of " + total);
    }

    private static boolean turnedAway(byte[] face, Vector3f camera) {
        float[] p = corner(face, 0);
        return switch (face[13]) {
            case DOWN -> camera.y >= p[1];
            case UP -> camera.y <= p[1];
            case NORTH -> camera.z >= p[2];
            case SOUTH -> camera.z <= p[2];
            case WEST -> camera.x >= p[0];
            default -> camera.x <= p[0];
        };
    }

    private static boolean outside(byte[] face, Vector3f camera, Matrix4f matrix) {
        int[] out = new int[4];
        for (int v = 0; v < 4; ++v) {
            float[] p = corner(face, v);
            var c = matrix.transform(new Vector4f(p[0] - camera.x, p[1] - camera.y, p[2] - camera.z, 1f));
            if (c.x < -c.w) out[0]++;
            if (c.x > c.w) out[1]++;
            if (c.y < -c.w) out[2]++;
            if (c.y > c.w) out[3]++;
        }
        return Arrays.stream(out).anyMatch(n -> n == 4);
    }

    private static float[] corner(byte[] face, int v) {
        var b = ByteBuffer.wrap(face).order(ByteOrder.LITTLE_ENDIAN);
        return new float[] {b.getShort(v * 24) & 0xFFFF, b.getShort(v * 24 + 2) & 0xFFFF, b.getShort(v * 24 + 4) & 0xFFFF};
    }

    private static int[] visible(FarTerrainRuns runs, float x, float y, float z, Matrix4f matrix) {
        int[] out = new int[runs.maxRanges() * 2];
        return Arrays.copyOf(out, runs.visible(x, y, z, new FarTerrainRuns.View(matrix), out) * 2);
    }

    private static FarTerrainRuns scan(byte[]... faces) {
        var data = ByteBuffer.allocateDirect(faces.length * 96 + 8).position(8);
        for (byte[] f : faces) data.put(f);
        return FarTerrainRuns.scan(data.position(8), faces.length * 4);
    }

    /** One quad as DH packs it: 24 bytes a corner, 16-bit position first, the direction at byte 13. */
    private static byte[] face(int direction, int x, int y, int z, int size) {
        var b = ByteBuffer.allocate(96).order(ByteOrder.LITTLE_ENDIAN);
        for (int v = 0; v < 4; ++v) {
            int s = (v == 1 || v == 2) ? size : 0, t = v >= 2 ? size : 0;
            boolean flatY = direction <= UP, flatZ = direction == NORTH || direction == SOUTH;
            b.putShort(v * 24, (short) (flatY || flatZ ? x + s : x));
            b.putShort(v * 24 + 2, (short) (flatY ? y : y + t));
            b.putShort(v * 24 + 4, (short) (flatY ? z + t : flatZ ? z : z + s));
            b.put(v * 24 + 13, (byte) direction);
        }
        return b.array();
    }
}
