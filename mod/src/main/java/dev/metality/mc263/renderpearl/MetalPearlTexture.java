package dev.metality.mc263.renderpearl;

import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.backend.common.BaseGpuTexture;
import dev.metality.backend.MetalGpuTexture;

/**
 * RenderPearl GpuTexture 之原生 MTLTexture 實作。
 */
public final class MetalPearlTexture extends BaseGpuTexture {

    private final MetalGpuTexture nativeTexture;

    public MetalPearlTexture(MetalGpuTexture nativeTexture, int usage, String label, GpuFormat format, int width, int height, int depthOrLayers, int mipLevels) {
        super(usage, label, format, width, height, depthOrLayers, mipLevels);
        this.nativeTexture = nativeTexture;
    }

    public MetalGpuTexture nativeTexture() {
        return nativeTexture;
    }

    private boolean closed;
    private int views;

    // RenderPearl permits the creator to drop ownership immediately after upload.
    // A full-range view shares the native handle and needs its own lifetime.
    synchronized MetalGpuTexture retainForView() {
        if (closed || nativeTexture.isClosed()) throw new IllegalStateException("Texture closed");
        views++;
        return nativeTexture;
    }

    synchronized void releaseView() {
        if (--views == 0 && closed) nativeTexture.close();
    }

    @Override
    public synchronized boolean isClosed() {
        return closed || nativeTexture.isClosed();
    }

    @Override
    public synchronized void close() {
        if (closed) return;
        closed = true;
        if (views == 0) nativeTexture.close();
    }
}
