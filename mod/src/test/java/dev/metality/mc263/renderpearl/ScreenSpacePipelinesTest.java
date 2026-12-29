package dev.metality.mc263.renderpearl;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.metality.nativebridge.MetalityFFM;
import org.junit.jupiter.api.Test;

/**
 * Distant Horizons 3.5 fades and composites its far terrain onto the world target with a screen quad: one RG32_FLOAT
 * position and no model-view. Sent to a shader pack program as world geometry, the corners land a block from the
 * camera and draw one huge dark triangle across the sky.
 */
class ScreenSpacePipelinesTest {
    private static MetalityFFM.VertexAttributeDesc[] attrs(int... formats) {
        var out = new MetalityFFM.VertexAttributeDesc[formats.length];
        int offset = 0;
        for (int i = 0; i < formats.length; i++) {
            out[i] = new MetalityFFM.VertexAttributeDesc(i, 0, offset, formats[i]);
            offset += 8;
        }
        return out;
    }

    @Test
    void distantHorizonsScreenQuadIsNotWorldGeometry() {
        assertTrue(ScreenSpacePipelines.isScreenSpace(
                "distantHorizons:VanillaFadeRenderer", attrs(MetalityFFM.VTX_FLOAT2), false));
        assertTrue(ScreenSpacePipelines.isScreenSpace(
                "distanthorizons:apply", attrs(MetalityFFM.VTX_FLOAT2), false));
    }

    @Test
    void worldPositionsStayWorldGeometry() {
        // Particle Rain, Skyboxify and entity-style pipelines carry a three-component position.
        assertFalse(ScreenSpacePipelines.isScreenSpace(
                "particlerain:pipeline/weather", attrs(MetalityFFM.VTX_FLOAT3, MetalityFFM.VTX_FLOAT2), true));
        assertFalse(ScreenSpacePipelines.isScreenSpace(
                "skyboxify:pipeline/skybox", attrs(MetalityFFM.VTX_FLOAT3, MetalityFFM.VTX_FLOAT2), false));
    }

    @Test
    void aTwoComponentPositionWithAModelViewIsStillPlaced() {
        assertFalse(ScreenSpacePipelines.isScreenSpace(
                "othermod:pipeline/flat", attrs(MetalityFFM.VTX_FLOAT2), true));
    }

    @Test
    void vanillaPipelinesKeepTheirOwnHandling() {
        // The sky blit and other vanilla passes have dedicated paths in the shader bridge.
        assertFalse(ScreenSpacePipelines.isScreenSpace(
                "minecraft:pipeline/blit_sky", attrs(MetalityFFM.VTX_FLOAT2), false));
    }

    @Test
    void pipelinesWithoutVertexInputAreLeftAlone() {
        assertFalse(ScreenSpacePipelines.isScreenSpace("othermod:pipeline/fullscreen", attrs(), false));
        assertFalse(ScreenSpacePipelines.isScreenSpace("othermod:pipeline/fullscreen", null, false));
    }
}
