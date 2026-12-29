package dev.metality.mc263.shader;

import java.util.Map;

/** Alpha references for cutout draws. Iris 1.12.5 discards section cutouts at 0.5 and other cutouts at 0.1. */
final class IrisAlphaTest {
    private static final float SECTION = 0.5f, OTHER = 0.1f;

    private IrisAlphaTest() {}

    /** Water and stained glass share the shadow cutout program, but Iris keeps them at the lower reference. */
    static boolean isSectionCutout(String pipelineName, boolean packedTerrain) {
        return packedTerrain && pipelineName.contains("cutout");
    }

    static float cutout(Map<String, Float> packOverrides, String worldPrefix, boolean section, boolean shadow) {
        String[] programs = shadow ? new String[]{"shadow"}
                : new String[]{"gbuffers_terrain_cutout", "gbuffers_terrain"};
        for (String program : programs) {
            Float value = packOverrides.get(program);
            if (value == null) value = packOverrides.get(worldPrefix + program);
            if (value != null) return value;
        }
        return section ? SECTION : OTHER;
    }
}
