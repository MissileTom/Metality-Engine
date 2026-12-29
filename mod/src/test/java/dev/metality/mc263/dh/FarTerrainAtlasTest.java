package dev.metality.mc263.dh;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.ByteBuffer;
import org.junit.jupiter.api.Test;

final class FarTerrainAtlasTest {

    @Test
    void eachMipPixelIsTheMeanOfFourUnsignedPixels() {
        var pixels = ByteBuffer.allocateDirect(4 * 4 * 4);
        for (int y = 0; y < 4; ++y) {
            for (int x = 0; x < 4; ++x) {
                boolean right = x >= 2, lower = y >= 2;
                pixels.put((byte) (right ? 250 : 10)).put((byte) (lower ? 200 : 100)).put((byte) (x % 2 * 255)).put((byte) 255);
            }
        }
        var half = FarTerrainAtlas.halve(pixels.flip(), 4);
        assertEquals(2 * 2 * 4, half.remaining());
        int[] expected = {10, 100, 127, 255, 250, 100, 127, 255, 10, 200, 127, 255, 250, 200, 127, 255};
        for (int i = 0; i < expected.length; ++i) assertEquals(expected[i], half.get(i) & 255, "byte " + i);
    }
}
