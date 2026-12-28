package dev.metality.mc263.renderpearl;

import com.mojang.renderpearl.backend.common.BaseGpuTextureView;
import dev.metality.backend.MetalGpuTexture;

/**
 * RenderPearl GpuTextureView 之原生 Metal TextureView 實作（精準隔離 baseMipLevel 與 mipLevels）。
 */
public final class MetalPearlTextureView extends BaseGpuTextureView {

    private final MetalGpuTexture resolvedTexture;
    private final boolean ownsSubView;
    private volatile boolean closed = false;

    public MetalPearlTextureView(MetalPearlTexture texture, int baseMipLevel, int mipLevels) {
        super(texture, baseMipLevel, mipLevels);
        MetalGpuTexture parent = texture.retainForView();
        try {
            ownsSubView = baseMipLevel != 0 || mipLevels != texture.getMipLevels();
            resolvedTexture = ownsSubView ? parent.createMipView(baseMipLevel, mipLevels) : parent;
        } catch (RuntimeException | Error failure) {
            texture.releaseView();
            throw failure;
        }
    }

    public MetalPearlTexture metalTexture() {
        return (MetalPearlTexture) texture();
    }

    public MetalGpuTexture resolvedNativeTexture() {
        return resolvedTexture;
    }

    @Override
    public boolean isClosed() {
        return closed || resolvedTexture.isClosed();
    }

    @Override
    public synchronized void close() {
        if (closed) return;
        closed = true;
        try {
            if (ownsSubView) resolvedTexture.close();
        } finally {
            metalTexture().releaseView();
        }
    }
}
