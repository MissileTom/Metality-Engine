package dev.metality.mc263.world;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MaterialWindowTest {
    private static final long SIZE = 256L * 128 * 256 * 2;

    private static void paint(MemorySegment m, int x, int y, int z, int dx, int dy, int dz) {
        for (int j = y * 16; j < y * 16 + 16; j++) {
            for (int k = z * 16; k < z * 16 + 16; k++) {
                long base = (j * 256L + k) * 256;
                for (int i = x * 16; i < x * 16 + 16; i++) {
                    int value = (j + dy) * 433 + (k + dz) * 199 + (i + dx);
                    m.setAtIndex(ValueLayout.JAVA_SHORT, base + i, (short) value);
                }
            }
        }
    }

    @Test void shiftedWindowEqualsRebuiltGridEvenForDiagonalAndVerticalMoves() {
        try (var arena = Arena.ofConfined()) {
            var grid = arena.allocate(SIZE, 16);
            var expected = arena.allocate(SIZE, 16);
            for (var offset : new int[][]{{0,0,16},{0,0,-16},{16,0,0},{-32,16,48},{16,-16,-16},{256,0,0},{0,-128,0}}) {
                int dx = offset[0], dy = offset[1], dz = offset[2];
                for (int y=0;y<8;y++) for (int z=0;z<16;z++) for (int x=0;x<16;x++) {
                    paint(grid,x,y,z,0,0,0);
                    paint(expected,x,y,z,dx,dy,dz);
                }
                var move = new MaterialWindow(dx, dy, dz);
                move.slide(grid);
                for (int z=0;z<16;z++) for (int x=0;x<16;x++) {
                    int mask = move.exposed(x,z);
                    for (int y=0;y<8;y++) if ((mask & (1 << y)) != 0) paint(grid,x,y,z,dx,dy,dz);
                }
                assertEquals(-1L,grid.mismatch(expected), java.util.Arrays.toString(offset));
            }
        }
    }

    @Test void refreshClearsUnloadedCellsAndPreservesAdjacentRows() {
        try (var arena = Arena.ofConfined()) {
            var grid = arena.allocate(SIZE,16).fill((byte)0xff);
            MaterialWindow.clear(grid, 3, 2, 5);
            for (int y=0;y<128;y++) for (int z=0;z<256;z++) for (int x=0;x<256;x++) {
                boolean inside = (x>>4)==3 && (y>>4)==2 && (z>>4)==5;
                if (grid.getAtIndex(ValueLayout.JAVA_SHORT,(y*256L+z)*256+x)!=(inside?0:-1)) fail("unexpected cleared region");
            }
        }
    }
    @Test void negativeAndPositiveOriginsCoverEachRefreshSlotExactlyOnce() {
        for (int start : new int[]{-31, -1, 0, 5, 123}) {
            var seen = new boolean[256];
            for (int z = start; z < start + 16; z++) {
                for (int x = -start; x < -start + 16; x++) {
                    int slot = MaterialWindow.slot(x, z);
                    assertFalse(seen[slot]);
                    seen[slot] = true;
                }
            }
        }
    }
}
