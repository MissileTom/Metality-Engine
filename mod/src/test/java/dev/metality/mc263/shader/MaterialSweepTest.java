package dev.metality.mc263.shader;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MaterialSweepTest {
    @Test void steadyUpdatesCoverEveryColumnOnceBeforePublishing() {
        var sweep = new MaterialSweep();
        sweep.reset(100);
        int cursor = 0;
        for (int frame = 0; frame <= 60; frame++) {
            var next = sweep.next(100 + frame * 1000L / 60);
            assertEquals(cursor, next.start());
            assertTrue(next.end() >= cursor && next.end() - cursor <= 5);
            cursor = next.end();
            assertEquals(frame == 60, next.complete());
        }
        assertEquals(256, cursor);
        assertEquals(0, sweep.next(1117).start());
    }

    @Test void stalledFramesStayBoundedAndResetDiscardsPartialWork() {
        var sweep = new MaterialSweep();
        sweep.reset(10);
        assertEquals(16, sweep.next(3010).end());
        assertEquals(16, sweep.next(3020).start());
        sweep.reset(4000);
        assertEquals(0, sweep.next(4000).end());
        int complete = 0;
        for (int i = 1; i <= 30; i++) {
            var next = sweep.next(4000 + i * 1000L / 30);
            if (next.complete()) complete++;
        }
        assertEquals(1, complete);
    }
}
