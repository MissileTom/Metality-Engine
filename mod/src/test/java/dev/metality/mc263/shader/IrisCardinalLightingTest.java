package dev.metality.mc263.shader;

import net.minecraft.world.level.CardinalLighting;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class IrisCardinalLightingTest {
    @Test
    void netherKeepsItsUpwardShadeOnEveryFace() {
        verify(CardinalLighting.NETHER, 0.9f);
    }

    @Test
    void defaultStaysFullyLit() {
        verify(CardinalLighting.DEFAULT, 1.0f);
    }

    @Test
    void usesTheWorldValueEvenForCustomLighting() {
        verify(new CardinalLighting(.2f, .73f, .5f, .4f, .1f, .6f), .73f);
    }

    private static void verify(CardinalLighting source, float up) {
        var uniform = IrisCardinalLighting.uniform(source);
        assertEquals(new CardinalLighting(up, up, up, up, up, up), uniform);
        assertEquals(uniform, IrisCardinalLighting.uniform(uniform));
    }
}
