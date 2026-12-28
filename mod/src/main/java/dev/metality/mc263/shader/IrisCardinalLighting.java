package dev.metality.mc263.shader;

import net.minecraft.world.level.CardinalLighting;

/** Iris disables directional shading by using the world's UP face for every direction. */
public final class IrisCardinalLighting {
    private static final CardinalLighting DEFAULT = all(CardinalLighting.DEFAULT.up());
    private static final CardinalLighting NETHER = all(CardinalLighting.NETHER.up());

    private IrisCardinalLighting() {}

    public static CardinalLighting uniform(CardinalLighting source) {
        float up = source.up();
        if (up == DEFAULT.up()) return DEFAULT;
        if (up == NETHER.up()) return NETHER;
        return all(up);
    }

    private static CardinalLighting all(float up) {
        return new CardinalLighting(up, up, up, up, up, up);
    }
}
