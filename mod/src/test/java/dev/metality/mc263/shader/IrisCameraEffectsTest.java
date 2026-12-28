package dev.metality.mc263.shader;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;

class IrisCameraEffectsTest {
    @Test void firstEyeLightSampleIsImmediateThenDecaysWithOneSecondHalfLife() {
        var light = new IrisCameraEffects.EyeLight();
        assertEquals(0, light.sample(0, .01f));
        assertEquals(40, light.sample(80, 1f));
        assertEquals(60, light.sample(80, 1f));
        assertEquals(30, light.sample(0, 1f));
        light.reset();
        assertEquals(240, light.sample(240, .01f));
    }

    @Test void shaderInputTruncatesFractionalBrightnessWithoutDiscardingHistory() {
        var light = new IrisCameraEffects.EyeLight();
        light.sample(0, 0f);
        assertEquals(79, light.sample(80, 7f));
        assertEquals(79, light.sample(80, 1.5f));
        assertEquals(47, light.sample(16, 1f));
    }

    @Test void linearFogHasNoExponentialDensity() {
        for (int medium : new int[]{0, 2, 3}) {
            assertEquals(0f, IrisCameraEffects.fogDensity(medium, 1f));
        }
    }

    @Test void waterVisionReducesDensityQuadratically() {
        assertEquals(.05f, IrisCameraEffects.fogDensity(1, 0f));
        assertEquals(.0425f, IrisCameraEffects.fogDensity(1, .5f), 1e-7f);
        assertEquals(.020000001f, IrisCameraEffects.fogDensity(1, 1f));
    }

    @Test void playerMoodIsBounded() {
        assertEquals(0f, IrisCameraEffects.mood(-.01f));
        assertEquals(.43f, IrisCameraEffects.mood(.43f));
        assertEquals(1f, IrisCameraEffects.mood(1.1f));
    }
}
