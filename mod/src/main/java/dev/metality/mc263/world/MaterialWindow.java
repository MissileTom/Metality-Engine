package dev.metality.mc263.world;

import java.lang.foreign.MemorySegment;

/** Movement of the 256 x 128 x 256 material window, in whole blocks. */
record MaterialWindow(int dx, int dy, int dz) {
    MaterialWindow {
        if (((dx | dy | dz) & 15) != 0) throw new IllegalArgumentException("Expected section-aligned movement");
    }

    // World-aligned slots ensure a moving camera cannot outrun the background sweep.
    static int slot(int chunkX, int chunkZ) {
        return (chunkZ & 15) * 16 + (chunkX & 15);
    }

    void slide(MemorySegment grid) {
        if ((dx | dy | dz) == 0 || dx <= -256 || dx >= 256 || dy <= -128 || dy >= 128
                || dz <= -256 || dz >= 256) return;
        // The flattened offset is constant throughout the overlap. MemorySegment.copy handles
        // overlap; wrapped edges must be cleared and resampled before publishing this buffer.
        long shift = ((dy * 256L + dz) * 256 + dx) * Short.BYTES;
        MemorySegment.copy(grid, Math.max(0L, shift), grid, Math.max(0L, -shift),
                grid.byteSize() - Math.abs(shift));
    }

    /** Mask of vertical sections not covered at the previous origin. */
    int exposed(int x, int z) {
        int oldX = x + (dx >> 4);
        int oldZ = z + (dz >> 4);
        if (oldX < 0 || oldX >= 16 || oldZ < 0 || oldZ >= 16 || dy <= -128 || dy >= 128) return 0xff;
        int shift = dy >> 4;
        return 0xff & ~(shift >= 0 ? 0xff >>> shift : 0xff << -shift);
    }

    static void clear(MemorySegment grid, int x, int y, int z) {
        for (int row = y * 16; row < y * 16 + 16; row++) {
            long offset = ((row * 256L + z * 16) * 256 + x * 16) * Short.BYTES;
            for (int i = 0; i < 16; i++, offset += 256 * Short.BYTES) {
                grid.asSlice(offset, 16 * Short.BYTES).fill((byte) 0);
            }
        }
    }
}
