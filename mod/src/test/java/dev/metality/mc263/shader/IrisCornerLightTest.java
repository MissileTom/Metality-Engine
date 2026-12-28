package dev.metality.mc263.shader;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;

final class IrisCornerLightTest {
    @Test void darkBoundaryKeepsTheLowestLitSample() {
        assertEquals(16, IrisCornerLight.blend(0, 0, 0, 16));
        assertEquals(20, IrisCornerLight.blend(32, 0, 16, 0));
        assertEquals(20, IrisCornerLight.blend(0, 16, 0, 32));
    }

    @Test void skyAndBlockUseSeparateMinima() {
        assertEquals(0x00340014, IrisCornerLight.blend(0x00300000, 0x00400010, 0, 32));
        assertEquals(0x00f00000, IrisCornerLight.blend(0, 0, 0x00f00000, 0));
    }

    @Test void allDarkAndFullyLitStayUnchanged() {
        assertEquals(0, IrisCornerLight.blend(0, 0, 0, 0));
        assertEquals(0x00f000f0, IrisCornerLight.blend(0xf000f0, 0xf000f0, 0xf000f0, 0xf000f0));
        assertEquals(40, IrisCornerLight.blend(16, 32, 48, 64));
    }

    @Test void allBlockLevelCombinationsMatchTheChannelAverage() {
        for (int packed = 0; packed < 65536; packed++) {
            int a = packed & 15, b = packed >> 4 & 15, c = packed >> 8 & 15, d = packed >> 12;
            int floor = 0;
            for (int level = 15; level > 0; level--) {
                if (level == a || level == b || level == c || level == d) floor = level;
            }
            int expected = 4 * (Math.max(a, floor) + Math.max(b, floor)
                    + Math.max(c, floor) + Math.max(d, floor));
            assertEquals(expected, IrisCornerLight.blend(a << 4, b << 4, c << 4, d << 4));
        }
    }
}
