package dev.metality.mc263.shader;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Geometry flags: 1 covers the whole face, 2 is parallel to it, 4 lies on it. */
final class IrisInsetFaceTest {
    @Test void loweredTopsBlendTheLightAboveThem() {
        assertTrue(IrisInsetFace.blends(2 | 1, false), "dirt path, farmland and bottom slab tops");
        assertTrue(IrisInsetFace.blends(2, false), "partial inset faces");
    }

    @Test void facesOnTheBlockBoundaryKeepTheirNormalSamples() {
        for (int flags = 4; flags < 8; flags++) {
            assertFalse(IrisInsetFace.blends(flags, false));
            assertFalse(IrisInsetFace.blends(flags, true));
        }
    }

    @Test void parallelFacesInsideFullCubesSampleOutside() {
        assertFalse(IrisInsetFace.blends(2, true));
        assertFalse(IrisInsetFace.blends(3, true));
    }

    @Test void slantedFacesAreLeftAlone() {
        assertFalse(IrisInsetFace.blends(0, false));
        assertFalse(IrisInsetFace.blends(1, false));
    }
}
