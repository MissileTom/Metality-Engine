package dev.metality.mc263.shader;

import dev.metality.shader.legacy.ShaderPackArchive;
import dev.metality.shader.legacy.IrisPropertiesAndOptionParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IrisShadowCastersTest {
    @Test
    void mobsAndOtherPlayersCastWhenThePackAsksForEntityShadows() {
        assertTrue(IrisShadowCasters.casts(true, true, false, false, 10, 0, 10, 2f, 26f));
        assertFalse(IrisShadowCasters.casts(false, true, false, false, 10, 0, 10, 2f, 26f));
        assertFalse(IrisShadowCasters.casts(true, true, false, true, 10, 0, 10, 2f, 26f), "spectator");
    }

    @Test
    void ownBodyCastsWithEitherSetting() {
        assertTrue(IrisShadowCasters.casts(false, true, true, false, 0, 0, 0, 2f, 26f));
        assertTrue(IrisShadowCasters.casts(true, false, true, false, 0, 0, 0, 2f, 26f));
        assertFalse(IrisShadowCasters.casts(false, false, true, false, 0, 0, 0, 2f, 26f));
    }

    @Test
    void distantEntitiesAreSkipped() {
        assertTrue(IrisShadowCasters.casts(true, true, false, false, 27, 0, 0, 2f, 26f));
        assertFalse(IrisShadowCasters.casts(true, true, false, false, 29, 0, 0, 2f, 26f));
        assertFalse(IrisShadowCasters.casts(true, true, false, false, 0, 40, 0, 2f, 26f));
    }

    @Test
    void rangeFollowsThePackSetting(@TempDir Path dir) throws Exception {
        Files.writeString(Files.createDirectories(dir.resolve("shaders")).resolve("common.glsl"), """
                #define ENTITY_SHADOW_DISTANCE 0.125 //[0.125 0.250 1.000]
                #ifndef END
                const float entityShadowDistanceMul = ENTITY_SHADOW_DISTANCE;
                #endif
                """);
        try (var archive = ShaderPackArchive.open(dir)) {
            assertEquals(26f, IrisShadowCasters.range(
                    IrisPropertiesAndOptionParser.parse(archive, Map.of()).packConfig(), 192f));
            assertEquals(50f, IrisShadowCasters.range(IrisPropertiesAndOptionParser.parse(
                    archive, Map.of("ENTITY_SHADOW_DISTANCE", "0.250")).packConfig(), 192f));
            assertEquals(194f, IrisShadowCasters.range(
                    IrisPropertiesAndOptionParser.parse(archive, Map.of(), 1).packConfig(), 192f), "the End is unscaled");
        }
    }
}
