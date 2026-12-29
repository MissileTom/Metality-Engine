package dev.metality.mc263.shader;

import dev.metality.shader.legacy.IrisPropertiesAndOptionParser;
import dev.metality.shader.legacy.ShaderPackArchive;
import net.minecraft.resources.Identifier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class IrisEntityIdsTest {
    private final IrisEntityIds ids = new IrisEntityIds();

    @Test
    void aTextureCarriesTheNumberOfTheEntityDrawnWithIt() {
        ids.record(Identifier.withDefaultNamespace("textures/entity/end_crystal/end_crystal.png"), 50000);
        assertEquals(50000, ids.of(Identifier.withDefaultNamespace("textures/entity/end_crystal/end_crystal.png")));
        assertEquals(0, ids.of(Identifier.withDefaultNamespace("textures/entity/cow/cow.png")));
    }

    @Test
    void aTextureSharedByDifferentEntitiesKeepsZeroForGood() {
        ids.record(Identifier.withDefaultNamespace("armor.png"), 50016);
        ids.record(Identifier.withDefaultNamespace("armor.png"), 50015);
        ids.record(Identifier.withDefaultNamespace("armor.png"), 50016);
        assertEquals(0, ids.of(Identifier.withDefaultNamespace("armor.png")));
        ids.record(Identifier.withDefaultNamespace("other.png"), 0);
        ids.record(Identifier.withDefaultNamespace("other.png"), 50012);
        assertEquals(0, ids.of(Identifier.withDefaultNamespace("other.png")), "an unlisted entity counts as a different one");
    }

    @Test
    void atlasesHoldManyThingsAndAreNeverRecorded() {
        ids.record(Identifier.withDefaultNamespace("textures/atlas/blocks.png"), 50076);
        assertEquals(0, ids.of(Identifier.withDefaultNamespace("textures/atlas/blocks.png")));
    }

    @Test
    void theViewersOwnBodyHasItsOwnNumberWhenThePackListsOne() {
        Map<String, Integer> pack = Map.of("minecraft:player", 50016, "minecraft:current_player", 50017);
        assertEquals(50016, IrisEntityIds.number(pack, "minecraft:player", false));
        assertEquals(50017, IrisEntityIds.number(pack, "minecraft:player", true));
        assertEquals(50016, IrisEntityIds.number(Map.of("minecraft:player", 50016), "minecraft:player", true));
        assertEquals(0, IrisEntityIds.number(pack, "minecraft:cow", false));
    }

    @Test
    void thePackListsEntitiesInEntityProperties(@TempDir Path dir) throws Exception {
        Files.writeString(Files.createDirectories(dir.resolve("shaders")).resolve("entity.properties"), """
                entity.50000 = end_crystal ender_crystal
                #if MC_VERSION >= 11300
                entity.50012 = iron_golem \\
                    aether:sentry
                #else
                entity.50099 = iron_golem
                #endif
                """);
        try (var archive = ShaderPackArchive.open(dir)) {
            assertEquals(Map.of("minecraft:end_crystal", 50000, "minecraft:ender_crystal", 50000,
                            "minecraft:iron_golem", 50012, "aether:sentry", 50012),
                    IrisPropertiesAndOptionParser.parse(archive, Map.of()).packConfig().entityIdMap());
        }
    }
}
