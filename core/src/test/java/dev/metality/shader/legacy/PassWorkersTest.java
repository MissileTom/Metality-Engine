package dev.metality.shader.legacy;

import dev.metality.spi.GlslSpirvTranspilerSpi;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PassWorkersTest {
    @Test void parallelPreparationMergesInDeclarationOrder() {
        var firstStarted = new CountDownLatch(1);
        var secondFinished = new CountDownLatch(1);
        try (var workers = new PassWorkers(2)) {
            var tasks = workers.submit(List.of(1, 2, 3), i -> {
                try {
                    if (i == 1) {
                        firstStarted.countDown();
                        assertTrue(secondFinished.await(5, TimeUnit.SECONDS));
                    } else if (i == 2) {
                        assertTrue(firstStarted.await(5, TimeUnit.SECONDS));
                        secondFinished.countDown();
                    }
                } catch (InterruptedException e) {
                    throw new AssertionError(e);
                }
                return i;
            });
            assertEquals(List.of(1, 2, 3), tasks.stream().map(PassWorkers::result).toList());
        }
    }

    @Test void reportsTheOriginalFailureAndFinishesBeforeClosingTheArchive() {
        var completed = new AtomicInteger();
        var failure = new IllegalArgumentException("bad include");
        var actual = assertThrows(IllegalArgumentException.class, () -> {
            try (var workers = new PassWorkers(2)) {
                var tasks = workers.submit(List.of(0, 1, 2), i -> {
                    if (i == 0) throw failure;
                    return completed.incrementAndGet();
                });
                PassWorkers.result(tasks.getFirst());
            }
        });
        assertSame(failure, actual);
        assertEquals(2, completed.get());
    }

    @Test void providersDoNotOptInByDefault() {
        GlslSpirvTranspilerSpi spi = (name, stage, source, hsr) -> null;
        assertFalse(spi.supportsConcurrentTranslation());
    }
}
