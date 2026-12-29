package dev.metality.shader.legacy;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Whether packs are prepared for Distant Horizons. Iris defines its macros and compiles the dh_* programs
 * only while DH is loaded with rendering on, and reloads the pack when that changes. The game sets this
 * before a pack load; without it every pack is prepared exactly as before.
 */
public final class DistantHorizonsSupport {

    private static volatile boolean active;

    private DistantHorizonsSupport() {}

    public static boolean active() {
        return active;
    }

    public static void setActive(boolean on) {
        active = on;
    }

    /**
     * Iris 1.12.5 StandardMacros: DISTANT_HORIZONS, DISTANT_HORIZONS_TEXTURES (dh_* programs can read DH's block
     * textures), and DH's block material numbers (EDhApiBlockMaterial order).
     */
    static Map<String, String> macros() {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("DISTANT_HORIZONS", "1");
        m.put("DISTANT_HORIZONS_TEXTURES", "1");
        String[] materials = {"UNKNOWN", "LEAVES", "STONE", "WOOD", "METAL", "DIRT", "LAVA", "DEEPSLATE",
                "SNOW", "SAND", "TERRACOTTA", "NETHER_STONE", "WATER", "GRASS", "AIR", "ILLUMINATED"};
        for (int i = 0; i < materials.length; ++i) {
            m.put("DH_BLOCK_" + materials[i], Integer.toString(i));
        }
        return m;
    }
}
