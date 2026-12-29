package dev.metality.mc263.shader;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IrisDepthBiasTest {
    @Test void aDecalPulledTowardsTheCameraStaysInFrontInStandardDepth() {
        float block = 0.5f;
        assertTrue(block + Mc263IrisBridge.standardDepthBias(1.0f) < block, "cracks and sign text must pass a less-than test");
        assertEquals(-10.0f, Mc263IrisBridge.standardDepthBias(10.0f));
        assertEquals(3.0f, Mc263IrisBridge.standardDepthBias(-3.0f));
    }

    @Test void noBiasStaysExactlyZero() {
        assertEquals(0.0f, Mc263IrisBridge.standardDepthBias(0.0f));
    }
}
