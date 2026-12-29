package dev.metality.mc263.shader;

import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

class IrisWaterShadeTest {
    private static final float LEVEL = 8 / 9f;

    private record Solid(Set<String> cells) implements IrisWaterShade.Cells {
        static Solid at(String... cells) { return new Solid(Set.of(cells)); }
        @Override public float shade(int x, int y, int z) { return opaque(x, y, z) ? 0.2f : 1f; }
        @Override public boolean opaque(int x, int y, int z) { return cells.contains(x + "," + y + "," + z); }
    }

    @Test
    void openWaterIsNotDarkened() {
        assertEquals(1f, IrisWaterShade.vertex(Solid.at(), 1, LEVEL, 1), 1e-6);
        assertEquals(-1, IrisWaterShade.pack(255, 1f, 1f, 1f, 1f));
    }

    @Test
    void aBankLevelWithTheWaterDarkensItsEdgeALittle() {
        var bank = Solid.at("1,0,0", "1,0,1", "1,0,-1");
        assertEquals(1 / 9f * 0.6f + LEVEL, IrisWaterShade.vertex(bank, 1, LEVEL, 1), 1e-6);
        assertEquals(1f, IrisWaterShade.vertex(bank, 0, LEVEL, 1), 1e-6, "the far side stays bright");
    }

    @Test
    void aBankAboveTheWaterDarkensItMuchMore() {
        var bank = Solid.at("1,0,0", "1,0,1", "1,1,0", "1,1,1");
        assertEquals(0.6f, IrisWaterShade.vertex(bank, 1, LEVEL, 1), 1e-6);
    }

    @Test
    void twoWallsHideTheCellBehindThem() {
        assertEquals(0.4f, IrisWaterShade.vertex(Solid.at("1,1,0", "0,1,1", "1,0,0", "0,0,1"), 1, LEVEL, 1), 1e-6);
    }

    @Test
    void everyCornerHasItsOwnByteAndAPlainValueIsRepeated() {
        assertEquals(0x33_66_99_FF, IrisWaterShade.pack(255, 1f, 0.6f, 0.4f, 0.2f));
        assertEquals(0x80_80_80_80, IrisWaterShade.corners(0x80));
        assertEquals(0x33_66_99_FF, IrisWaterShade.corners(0x33_66_99_FF), "already one byte per corner");
        assertEquals(-1, IrisWaterShade.corners(-1));
    }
}
