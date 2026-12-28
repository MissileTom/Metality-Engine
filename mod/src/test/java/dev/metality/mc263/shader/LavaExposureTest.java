package dev.metality.mc263.shader;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static dev.metality.mc263.shader.LavaExposure.Cell.*;
import static dev.metality.mc263.shader.LavaExposure.hidden;

class LavaExposureTest {
    @Test void matchSodiumSideCornersWithinTheHalfSprite() {
        // Vanilla emits top left, top right, bottom right, bottom left.
        // In this vertex order Sodium assigns U = 1/2, 0, 0, 1/2.
        float[] vanilla = {0, .5f, .5f, 0};
        float[] expected = {.5f, 0, 0, .5f};
        for (int i = 0; i < vanilla.length; i++) {
            assertEquals(expected[i], LavaExposure.sideU(vanilla[i]));
        }
        assertEquals(.25f, LavaExposure.sideU(.25f));
    }

    @Test void fullyCoveredPoolHasNoVisibleTop() {
        assertTrue(hidden((x,z) -> COVERED));
    }

    @Test void keepSurfaceNextToAnOpeningInEachDirection() {
        for (int side : new int[]{-2,2}) {
            assertFalse(hidden((x,z) -> x == side ? EXPOSED : COVERED));
            assertFalse(hidden((x,z) -> z == side ? EXPOSED : COVERED));
        }
    }

    @Test void respectsSolidBarriersAndCorners() {
        assertTrue(hidden((x,z) -> x == 0 && z == 0 ? COVERED : x*z == 0 ? BLOCKED : EXPOSED));
        assertFalse(hidden((x,z) -> x == 2 && z == -2 ? EXPOSED : COVERED));
    }

    @Test void staysInsideRegionAndReadsEachCellOnce() {
        boolean[][] seen = new boolean[5][5];
        assertTrue(hidden((x,z) -> {
            assertFalse(seen[x+2][z+2]);
            seen[x+2][z+2] = true;
            return COVERED;
        }));
        for (var row : seen) for (var cell : row) assertTrue(cell);
    }

    @Test void stopsAsSoonAsAnExposedSourceIsFound() {
        assertFalse(hidden((x,z) -> {
            assertEquals(0, x);
            assertEquals(0, z);
            return EXPOSED;
        }));
    }
}
