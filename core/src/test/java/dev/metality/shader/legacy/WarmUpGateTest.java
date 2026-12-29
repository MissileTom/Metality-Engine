package dev.metality.shader.legacy;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import org.junit.jupiter.api.Test;

final class WarmUpGateTest {
    @Test
    void closingWaitsForTheTranslationInProgressAndLetsNoMoreIn() throws Exception {
        var gate = new WarmUpGate();
        var inside = new CountDownLatch(1);
        var finish = new CountDownLatch(1);
        var worker = Thread.ofPlatform().daemon().start(() -> gate.run(() -> {
            inside.countDown();
            try {
                finish.await();
            } catch (InterruptedException e) {
                throw new AssertionError(e);
            }
        }));
        inside.await();
        var closing = Thread.ofPlatform().daemon().start(gate::close);
        assertFalse(closing.join(Duration.ofMillis(200)), "the native library could be freed while in use");
        finish.countDown();
        assertTrue(closing.join(Duration.ofSeconds(5)));
        worker.join();
        assertFalse(gate.run(() -> { throw new AssertionError("ran after closing"); }));
    }
}
