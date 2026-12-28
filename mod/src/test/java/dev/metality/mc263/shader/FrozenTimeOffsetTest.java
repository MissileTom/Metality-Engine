package dev.metality.mc263.shader;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;

class FrozenTimeOffsetTest {
    @Test void remoteDaylightFreezeDoesNotPauseEuphoriaAnimations() {
        assertEquals(false, FrozenTimeOffset.shouldAccumulate(false, true));
        assertEquals(false, FrozenTimeOffset.shouldAccumulate(false, false));
        assertEquals(false, FrozenTimeOffset.shouldAccumulate(true, false));
        assertEquals(true, FrozenTimeOffset.shouldAccumulate(true, true));
    }

    @Test void accumulatesOnlyWhilePausedAndCapsTransitionStalls() {
        var offset = new FrozenTimeOffset();
        assertEquals(0f, offset.sample(0, true));
        assertEquals(.1f, offset.sample(100_000_000, true));
        assertEquals(.1f, offset.sample(400_000_000, false));
        assertEquals(.35f, offset.sample(4_000_000_000L, true));
        assertEquals(.35f, offset.sample(5_000_000_000L, false));
    }
}
