package dev.metality.mc263.shader;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.material.Fluids;

/** Visibility of a source surface under a solid ceiling, including access from the side. */
public final class LavaExposure {
    enum Cell { COVERED, BLOCKED, EXPOSED }

    @FunctionalInterface
    interface Surface {
        Cell sample(int x, int z);
    }

    private static final int WIDTH = 5;
    private static final int CENTER = 12;
    private static final int LEFT = 0b00001_00001_00001_00001_00001;
    private static final int RIGHT = LEFT << (WIDTH - 1);
    private static final int ALL = (1 << (WIDTH * WIDTH)) - 1;

    private LavaExposure() {}

    /** A flowing side uses half of the sprite. Match Sodium's U order before atlas interpolation. */
    public static float sideU(float u) {
        return .5f - u;
    }

    public static boolean hidden(BlockGetter level, BlockPos pos) {
        var cursor = pos.mutable();
        if (!level.getBlockState(cursor.move(0, 1, 0)).isSolidRender()) return false;
        return hidden((dx, dz) -> {
            if (dx == 0 && dz == 0) return Cell.COVERED;
            var state = level.getBlockState(cursor.setWithOffset(pos, dx, 0, dz));
            if (state.isSolidRender()) return Cell.BLOCKED;
            if (!state.getFluidState().isSourceOfType(Fluids.LAVA)) return Cell.EXPOSED;
            var above = level.getBlockState(cursor.move(0, 1, 0));
            if (above.getFluidState().isSourceOfType(Fluids.LAVA)) return Cell.BLOCKED;
            return above.isSolidRender() ? Cell.COVERED : Cell.EXPOSED;
        });
    }

    // Flood only the connected source surface. The bit mask bounds chunk reads to two
    // blocks in each direction without allocating a queue for each fluid face.
    static boolean hidden(Surface surface) {
        int pending = 1 << CENTER;
        int seen = 0;
        while (pending != 0) {
            int index = Integer.numberOfTrailingZeros(pending);
            int bit = 1 << index;
            pending &= ~bit;
            seen |= bit;
            Cell cell = surface.sample(index % WIDTH - 2, index / WIDTH - 2);
            if (cell == Cell.EXPOSED) return false;
            if (cell == Cell.BLOCKED) continue;
            int adjacent = ((bit & ~LEFT) >>> 1) | ((bit & ~RIGHT) << 1)
                    | (bit >>> WIDTH) | (bit << WIDTH);
            pending |= adjacent & ALL & ~seen;
        }
        return true;
    }
}
