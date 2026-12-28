package dev.metality.shader.legacy;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/** Iris indexes vanilla biomes by Biomes registration order, not world registry IDs. */
public final class IrisBiomeIds {
    private IrisBiomeIds() {}

    private static final Map<String, Integer> IDS = new HashMap<>();
    private static final Map<String, Integer> CONSTANTS = new HashMap<>();

    static {
        // Pinned to 26.4.1. Recheck against the vanilla bootstrap on game updates.
        String[] names = {
            "the_void", "plains", "sunflower_plains", "snowy_plains",
            "ice_spikes", "desert", "swamp", "mangrove_swamp",
            "forest", "flower_forest", "birch_forest", "dappled_forest",
            "dark_forest", "pale_garden", "old_growth_birch_forest", "old_growth_pine_taiga",
            "old_growth_spruce_taiga", "taiga", "snowy_taiga", "savanna",
            "savanna_plateau", "windswept_hills", "windswept_gravelly_hills", "windswept_forest",
            "windswept_savanna", "jungle", "sparse_jungle", "bamboo_jungle",
            "badlands", "eroded_badlands", "wooded_badlands", "meadow",
            "cherry_grove", "grove", "snowy_slopes", "frozen_peaks",
            "jagged_peaks", "stony_peaks", "river", "frozen_river",
            "beach", "snowy_beach", "stony_shore", "warm_ocean",
            "lukewarm_ocean", "deep_lukewarm_ocean", "ocean", "deep_ocean",
            "cold_ocean", "deep_cold_ocean", "frozen_ocean", "deep_frozen_ocean",
            "mushroom_fields", "dripstone_caves", "lush_caves", "deep_dark",
            "sulfur_caves", "ice_caves", "nether_wastes", "warped_forest",
            "crimson_forest", "soul_sand_valley", "basalt_deltas", "the_end",
            "end_highlands", "end_midlands", "small_end_islands", "end_barrens"
        };
        for (int i = 0; i < names.length; i++) {
            IDS.put(names[i], i);
            CONSTANTS.put("BIOME_" + names[i].toUpperCase(Locale.ROOT), i);
        }
        String[] categories = {
                "NONE", "TAIGA", "EXTREME_HILLS", "JUNGLE", "MESA", "PLAINS", "SAVANNA",
                "ICY", "THE_END", "BEACH", "FOREST", "OCEAN", "DESERT", "RIVER", "SWAMP",
                "MUSHROOM", "NETHER", "MOUNTAIN", "UNDERGROUND"
        };
        for (int i = 0; i < categories.length; i++) CONSTANTS.put("CAT_" + categories[i], i);
    }

    public static int id(String path) {
        return IDS.getOrDefault(path, -1);
    }

    static int constant(String name) {
        // Unknown identifiers must never match an unmapped modded biome (-1).
        return CONSTANTS.getOrDefault(name, Integer.MIN_VALUE);
    }
}
