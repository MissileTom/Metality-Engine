package dev.metality.mc263.shader;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OpaqueProgramTest {
    @Test void breakingCracksKeepTheirAlphaTest() {
        // Without it the blank part of the crack texture doubles the brightness of the block.
        assertFalse(Mc263IrisBridge.usesOpaqueProgram("minecraft:pipeline/crumbling"));
    }

    @Test void otherPipelinesKeepTheirProgram() {
        assertFalse(Mc263IrisBridge.usesOpaqueProgram("minecraft:pipeline/armor_cutout_no_cull"));
        assertFalse(Mc263IrisBridge.usesOpaqueProgram("minecraft:pipeline/item_cutout"));
        assertTrue(Mc263IrisBridge.usesOpaqueProgram("minecraft:pipeline/lines"));
        assertTrue(Mc263IrisBridge.usesOpaqueProgram("minecraft:pipeline/beacon_beam_opaque"));
    }
}
