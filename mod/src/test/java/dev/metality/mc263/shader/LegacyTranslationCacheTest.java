package dev.metality.mc263.shader;

import dev.metality.spi.GlslSpirvTranspilerSpi.TranspiledMsl;
import static dev.metality.spi.GlslSpirvTranspilerSpi.ShaderStage.*;
import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;

class LegacyTranslationCacheTest {
    private static final TranspiledMsl MSL = new TranspiledMsl("msl", "main0", 1, 2, 3);

    @Test void fullShaderAndOptionsIdentifyTranslation() {
        var cache = new LegacyTranslationCache(1000);
        var key = new LegacyTranslationCache.Key("p", VERTEX, "Aa", false, false);
        assertSame(MSL, cache.resolve(key, () -> MSL));
        assertSame(MSL, cache.resolve(key, () -> fail("recompiled")));
        for (var changed : java.util.List.of(
                new LegacyTranslationCache.Key("p", VERTEX, "BB", false, false),
                new LegacyTranslationCache.Key("p", FRAGMENT, "Aa", false, false),
                new LegacyTranslationCache.Key("p", VERTEX, "Aa", true, false),
                new LegacyTranslationCache.Key("p", VERTEX, "Aa", false, true),
                new LegacyTranslationCache.Key("q", VERTEX, "Aa", false, false))) {
            assertThrows(IllegalStateException.class, () -> cache.resolve(changed, () -> {
                throw new IllegalStateException();
            }));
            assertSame(MSL, cache.resolve(changed, () -> MSL));
        }
    }

    @Test void respectsBudgetAndAccessOrder() {
        var cache = new LegacyTranslationCache(20);
        var a = new LegacyTranslationCache.Key("a", VERTEX, "x", false, false);
        var b = new LegacyTranslationCache.Key("b", VERTEX, "x", false, false);
        var c = new LegacyTranslationCache.Key("c", VERTEX, "x", false, false);
        cache.resolve(a, () -> MSL);
        cache.resolve(b, () -> MSL);
        cache.resolve(a, () -> fail("a evicted early"));
        cache.resolve(c, () -> MSL);
        cache.resolve(a, () -> fail("wrong entry evicted"));
        var huge = new LegacyTranslationCache.Key("big", VERTEX, "x".repeat(100), false, false);
        cache.resolve(huge, () -> MSL);
        cache.resolve(a, () -> fail("oversized entry displaced a"));
        assertThrows(IllegalStateException.class, () -> cache.resolve(b, () -> { throw new IllegalStateException(); }));
    }

    @Test void concurrentMissesDoNotBlockCompilersOrDoubleChargeTheBudget() throws Exception {
        var cache = new LegacyTranslationCache(20);
        var key = new LegacyTranslationCache.Key("p", VERTEX, "x", false, false);
        var barrier = new java.util.concurrent.CyclicBarrier(2);
        java.util.concurrent.Callable<TranspiledMsl> work = () -> cache.resolve(key, () -> {
            try {
                barrier.await(5, java.util.concurrent.TimeUnit.SECONDS);
            } catch (Exception failure) {
                throw new AssertionError(failure);
            }
            return new TranspiledMsl("msl", "main0", 1, 2, 3);
        });
        try (var pool = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var a = pool.submit(work);
            var b = pool.submit(work);
            assertSame(a.get(), b.get());
        }
        cache.resolve(new LegacyTranslationCache.Key("q", VERTEX, "x", false, false), () -> MSL);
        cache.resolve(key, () -> fail("duplicate charge evicted a cached result"));
    }
}
