package dev.metality.mc263.shader;

import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

/** Corner darkening for the water surface. Vanilla gives water none; Sodium, and so Iris, does. */
public final class IrisWaterShade {
    private static final float BOTTOM = 0.01f;

    interface Cells {
        float shade(int x, int y, int z);

        boolean opaque(int x, int y, int z);
    }

    private IrisWaterShade() {}

    /** One brightness byte per corner for the top of the water, seen from either side; other faces are unchanged. */
    public static int surface(BlockAndTintGetter level, BlockPos pos, BakedQuad quad, int brightness) {
        if (!isSurface(quad)) return brightness;
        Cells cells = new Cells() {
            private final BlockPos.MutableBlockPos cell = new BlockPos.MutableBlockPos();

            @Override public float shade(int x, int y, int z) {
                cell.setWithOffset(pos, x, y, z);
                return level.getBlockState(cell).getShadeBrightness(level, cell);
            }

            @Override public boolean opaque(int x, int y, int z) {
                return !level.getBlockState(cell.setWithOffset(pos, x, y, z)).isLightPermeable();
            }
        };
        return pack(brightness, vertex(cells, quad, 0), vertex(cells, quad, 1), vertex(cells, quad, 2), vertex(cells, quad, 3));
    }

    private static boolean isSurface(BakedQuad quad) {
        if (quad.direction() == Direction.UP) return true;
        if (quad.direction() != Direction.DOWN) return false;
        for (int i = 0; i < 4; i++) if (quad.position(i).y() > BOTTOM) return true;
        return false;
    }

    private static float vertex(Cells cells, BakedQuad quad, int i) {
        var at = quad.position(i);
        return vertex(cells, at.x(), at.y(), at.z());
    }

    /** Blends the darkening at the water's own level with the level above, by how high the surface stands. */
    static float vertex(Cells cells, float x, float y, float z) {
        float height = Math.clamp(y, 0f, 1f);
        int sideX = x > 0.5f ? 1 : -1, sideZ = z > 0.5f ? 1 : -1;
        return (1 - height) * corner(cells, 0, sideX, sideZ) + height * corner(cells, 1, sideX, sideZ);
    }

    private static float corner(Cells cells, int y, int x, int z) {
        float alongX = cells.shade(x, y, 0);
        boolean hidden = cells.opaque(x, y, 0) && cells.opaque(0, y, z);
        return (cells.shade(0, y, 0) + alongX + cells.shade(0, y, z) + (hidden ? alongX : cells.shade(x, y, z))) / 4;
    }

    static int pack(int brightness, float a, float b, float c, float d) {
        return scale(brightness, a) | scale(brightness, b) << 8 | scale(brightness, c) << 16 | scale(brightness, d) << 24;
    }

    private static int scale(int brightness, float by) {
        return Math.clamp(Math.round(brightness * by), 1, 255);
    }

    /** Vanilla repeats one byte for all corners. A value from {@link #pack} already has four, none of them zero. */
    public static int corners(int brightness) {
        return (brightness & ~255) == 0 ? brightness * 0x01010101 : brightness;
    }
}
