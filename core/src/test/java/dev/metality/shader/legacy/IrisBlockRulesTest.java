package dev.metality.shader.legacy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The expected numbers follow Iris: rules in file order, the first that fits a state wins, tags only after all named blocks. */
class IrisBlockRulesTest {
    @TempDir Path dir;

    private IrisBlockRules rules(String text) throws Exception {
        Files.writeString(Files.createDirectories(dir.resolve("shaders")).resolve("block.properties"), text);
        try (var archive = ShaderPackArchive.open(dir)) {
            return IrisPropertiesAndOptionParser.parse(archive, Map.of()).packConfig().blockRules();
        }
    }

    private static int id(IrisBlockRules rules, String block, Map<String, String> state, String... tags) {
        return rules.resolve(block, state::get, Set.of(tags)::contains);
    }

    @Test void theStateOfABlockPicksItsNumber() throws Exception {
        var rules = rules("""
                block.10629 = cave_vines_plant:berries=false cave_vines:berries=false
                block.10632 = cave_vines_plant:berries=true cave_vines:berries=true
                block.10005 = fern minecraft:tall_grass:half=lower
                block.10021 = tall_grass:half=upper
                block.10700 = candle:lit=true:candles=2
                """);
        assertEquals(10629, id(rules, "minecraft:cave_vines", Map.of("berries", "false", "age", "3")));
        assertEquals(10632, id(rules, "minecraft:cave_vines", Map.of("berries", "true", "age", "3")));
        assertEquals(10005, id(rules, "minecraft:tall_grass", Map.of("half", "lower")));
        assertEquals(10021, id(rules, "minecraft:tall_grass", Map.of("half", "upper")));
        assertEquals(10005, id(rules, "minecraft:fern", Map.of()));
        assertEquals(10700, id(rules, "minecraft:candle", Map.of("lit", "true", "candles", "2")));
        assertEquals(0, id(rules, "minecraft:candle", Map.of("lit", "true", "candles", "1")), "every listed value must fit");
        assertEquals(0, id(rules, "minecraft:stone", Map.of()));
    }

    @Test void theFirstRuleThatFitsWinsAndAnUnknownPropertyIsIgnored() throws Exception {
        var rules = rules("""
                block.1 = lamp:lit=true
                block.2 = lamp
                block.3 = lamp:lit=false
                block.4 = plank:colour=red
                """);
        assertEquals(1, id(rules, "minecraft:lamp", Map.of("lit", "true")));
        assertEquals(2, id(rules, "minecraft:lamp", Map.of("lit", "false")));
        assertEquals(4, id(rules, "minecraft:plank", Map.of()));
    }

    @Test void tagsComeAfterAllNamedBlocks() throws Exception {
        var rules = rules("""
                #if IRIS_TAG_SUPPORT > 1
                #define tags_vines %cave_vines %mod:other
                #endif
                block.10629 = cave_vines:berries=false tags_vines
                block.10632 = cave_vines:berries=true
                block.10700 = %candles:lit=true
                """);
        assertEquals(10632, id(rules, "minecraft:cave_vines", Map.of("berries", "true"), "minecraft:cave_vines"));
        assertEquals(10629, id(rules, "minecraft:new_vine", Map.of(), "minecraft:cave_vines"));
        assertEquals(10629, id(rules, "x:y", Map.of(), "mod:other"));
        assertEquals(10700, id(rules, "minecraft:red_candle", Map.of("lit", "true"), "minecraft:candles"));
        assertEquals(0, id(rules, "minecraft:red_candle", Map.of("lit", "false"), "minecraft:candles"));
    }

    @Test void onlyTheActiveVersionCountsAndModdedNamesKeepTheirNamespace() throws Exception {
        var rules = rules("""
                #if MC_VERSION >= 11300
                block.7 = grass_block \\
                    quark:lamp:lit=true
                #else
                block.8 = grass_block
                #endif
                """);
        assertEquals(7, id(rules, "minecraft:grass_block", Map.of()));
        assertEquals(7, id(rules, "quark:lamp", Map.of("lit", "true")));
        assertEquals(0, id(rules, "minecraft:lamp", Map.of("lit", "true")));
    }
}
