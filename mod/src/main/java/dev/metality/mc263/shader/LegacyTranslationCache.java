package dev.metality.mc263.shader;

import dev.metality.spi.GlslSpirvTranspilerSpi.ShaderStage;
import dev.metality.spi.GlslSpirvTranspilerSpi.TranspiledMsl;
import java.util.LinkedHashMap;
import java.util.function.Supplier;

/** Per-transpiler LRU for immutable shader text only. The budget counts UTF-16 code units. */
final class LegacyTranslationCache {
    record Key(String label, ShaderStage stage, String glsl, boolean stripDiscard, boolean fp16) {}

    private final LinkedHashMap<Key, TranspiledMsl> entries = new LinkedHashMap<>(64, .75f, true);
    private final long budget;
    private long used;

    LegacyTranslationCache(long budget) {
        this.budget = budget;
    }

    private static long size(Key key, TranspiledMsl output) {
        return (long) key.label().length() + key.glsl().length()
                + output.mslSource().length() + output.entryPointName().length();
    }

    TranspiledMsl resolve(Key key, Supplier<TranspiledMsl> compiler) {
        synchronized (this) {
            var hit = entries.get(key);
            if (hit != null) return hit;
        }
        // Independent shader stages compile concurrently. Failed translations never enter the cache.
        var result = compiler.get();
        long weight = size(key, result);
        if (weight > budget) return result;
        synchronized (this) {
            var hit = entries.get(key);
            if (hit != null) return hit;
            while (used + weight > budget || entries.size() >= 512) {
                var oldest = entries.pollFirstEntry();
                used -= size(oldest.getKey(), oldest.getValue());
            }
            entries.put(key, result);
            used += weight;
        }
        return result;
    }
}
