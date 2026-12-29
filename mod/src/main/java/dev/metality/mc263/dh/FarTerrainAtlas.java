package dev.metality.mc263.dh;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.textures.GpuTexture;
import dev.metality.backend.MetalGpuTexture;
import dev.metality.mc263.renderpearl.MetalPearlTexture;
import java.nio.ByteBuffer;

/**
 * Distant Horizons' block textures, 16 pixels a tile and 256 tiles a row, with the mip levels Iris 1.12.5 makes
 * (IrisBlockTextureAtlas). A tile holds the block's colour relative to the LOD's flat colour. It has no DH types.
 */
public final class FarTerrainAtlas {

    static final int TILE = 16;
    /** 16, 8, 4, 2 and 1 pixels. */
    static final int LEVELS = 5;

    private GpuTexture texture;

    /** DH writes every tile again after a resize, so nothing is copied over. */
    void resize(int width, int height) {
        if (texture != null) {
            if (texture.getWidth(0) == width && texture.getHeight(0) == height) return;
            texture.close();
        }
        texture = RenderSystem.getDevice().createTexture("Metality DH block atlas",
                GpuTexture.USAGE_TEXTURE_BINDING | GpuTexture.USAGE_COPY_DST, GpuFormat.RGBA8_UNORM, width, height, 1, LEVELS);
    }

    void write(ByteBuffer pixels, int x, int y, int width, int height) {
        if (width != TILE || height != TILE) {
            throw new IllegalArgumentException("Distant Horizons tile is " + width + " x " + height + ", expected " + TILE);
        }
        if (texture instanceof MetalPearlTexture metal) upload(metal.nativeTexture(), pixels, x, y);
    }

    /**
     * DH uploads new tiles from inside the world pass, where Minecraft's encoder refuses texture writes. The native
     * upload closes the open Metal encoder first, and the next draw opens another on the same targets.
     */
    public static void upload(MetalGpuTexture atlas, ByteBuffer pixels, int x, int y) {
        ByteBuffer level = pixels;
        for (int mip = 0; mip < LEVELS; ++mip) {
            int size = TILE >> mip;
            if (mip > 0) level = halve(level, size * 2);
            atlas.uploadSubImage(mip, x >> mip, y >> mip, size, size, level, size * 4);
        }
    }

    /** Zero before DH has made the atlas; the pack then reads white. */
    long handle() {
        return texture instanceof MetalPearlTexture metal ? metal.nativeTexture().handle() : 0L;
    }

    /** The mean of each two by two block, channel by channel, rounded down as Iris does. */
    static ByteBuffer halve(ByteBuffer rgba, int size) {
        int half = size / 2;
        int base = rgba.position();
        ByteBuffer out = ByteBuffer.allocateDirect(half * half * 4);
        for (int y = 0; y < half; ++y) {
            for (int x = 0; x < half; ++x) {
                int first = base + (y * 2 * size + x * 2) * 4;
                for (int c = 0; c < 4; ++c) {
                    int sum = (rgba.get(first + c) & 255) + (rgba.get(first + 4 + c) & 255)
                            + (rgba.get(first + size * 4 + c) & 255) + (rgba.get(first + size * 4 + 4 + c) & 255);
                    out.put((byte) (sum / 4));
                }
            }
        }
        return out.flip();
    }
}
