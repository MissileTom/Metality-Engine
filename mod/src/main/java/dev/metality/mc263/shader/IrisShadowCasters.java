package dev.metality.mc263.shader;

import dev.metality.shader.legacy.IrisPropertiesAndOptionParser.IrisPackConfig;

/** Which entities enter the pack's shadow map. Packs fade them out just beyond {@link #range}. */
public final class IrisShadowCasters {
    private IrisShadowCasters() {}

    /** Zero when the pack draws no entity shadows at all. */
    static float range(IrisPackConfig config, float shadowDistance) {
        if (!config.shadowEntities() && !config.shadowPlayer()) return 0f;
        return shadowDistance * config.entityShadowDistanceMul() + 2f;
    }

    public static boolean casts(boolean shadowEntities, boolean shadowPlayer, boolean localPlayer, boolean spectator,
                                double dx, double dy, double dz, float size, float range) {
        if (range <= 0f || spectator || !(shadowEntities || (shadowPlayer && localPlayer))) return false;
        double reach = range + size;
        // The pack measures horizontal length and height separately.
        return dx * dx + dz * dz <= reach * reach && Math.abs(dy) <= reach;
    }
}
