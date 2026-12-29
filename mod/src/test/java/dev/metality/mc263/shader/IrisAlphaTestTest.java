package dev.metality.mc263.shader;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IrisAlphaTestTest {
    @Test
    void sectionCutoutsUseTheIrisHalfAlphaInBothPasses() {
        assertEquals(0.5f, IrisAlphaTest.cutout(Map.of(), "world0/", true, false));
        assertEquals(0.5f, IrisAlphaTest.cutout(Map.of(), "world0/", true, true));
    }

    @Test
    void movingBlocksAndEntityShadowsKeepOneTenth() {
        assertEquals(0.1f, IrisAlphaTest.cutout(Map.of(), "world0/", false, false));
        assertEquals(0.1f, IrisAlphaTest.cutout(Map.of(), "world0/", false, true));
    }

    @Test
    void translucentSectionsAreNotTreatedAsCutouts() {
        assertTrue(IrisAlphaTest.isSectionCutout("minecraft:pipeline/cutout_terrain", true));
        assertFalse(IrisAlphaTest.isSectionCutout("minecraft:pipeline/translucent_terrain", true));
        assertFalse(IrisAlphaTest.isSectionCutout("minecraft:pipeline/cutout_block", false));
    }

    @Test
    void packSettingsStillWin() {
        assertEquals(0.3f, IrisAlphaTest.cutout(Map.of("gbuffers_terrain", 0.3f), "world0/", true, false));
        assertEquals(0.2f, IrisAlphaTest.cutout(
                Map.of("gbuffers_terrain", 0.3f, "gbuffers_terrain_cutout", 0.2f), "world0/", true, false));
        assertEquals(0.4f, IrisAlphaTest.cutout(Map.of("world0/shadow", 0.4f), "world0/", true, true));
    }
}
