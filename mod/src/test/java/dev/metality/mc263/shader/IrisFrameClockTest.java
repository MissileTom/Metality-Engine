package dev.metality.mc263.shader;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;

class IrisFrameClockTest {
    @Test void frameCounterRestartsWithThePipelineAndWrapsIndependentlyOfElapsedTime() {
        var clock = new IrisFrameClock();
        assertEquals(0, clock.frame());
        clock.begin(0);
        assertEquals(1, clock.frame());
        clock.begin(3_600_000_000_000L);
        assertEquals(2, clock.frame());
        clock.reset();
        assertEquals(0, clock.frame());
        for (int i = 1; i < 720720; i++) clock.begin(i * 1_000_000L);
        assertEquals(720719, clock.frame());
        clock.begin(720720_000_000L);
        assertEquals(0, clock.frame());
        clock.begin(720721_000_000L);
        assertEquals(1, clock.frame());
    }

    @Test void measuresWholeMillisecondsAndDoesNotClipStalls() {
        var clock = new IrisFrameClock();
        clock.begin(0);
        assertEquals(0f, clock.delta());
        clock.begin(33_999_999);
        assertEquals(.033f, clock.delta());
        clock.begin(385_000_000);
        assertEquals(.351f, clock.delta());
        assertEquals(.384f, clock.elapsed(), 1e-6f);
    }

    @Test void resetsOnPipelineChangeAndAtOneHour() {
        var clock = new IrisFrameClock();
        clock.begin(500);
        clock.begin(3_600_000_000_500L);
        assertEquals(0f, clock.elapsed());
        clock.begin(3_601_000_000_500L);
        assertEquals(1f, clock.elapsed());
        clock.reset();
        clock.begin(3_671_000_000_500L);
        assertEquals(0f, clock.elapsed());
        assertEquals(0f, clock.delta());
    }
}
