package dev.metality.shader.legacy;

import dev.metality.backend.MetalGpuDevice;
import dev.metality.nativebridge.MetalityFFM;
import dev.metality.shader.legacy.IrisPropertiesAndOptionParser.IrisPackConfig;
import java.lang.foreign.MemorySegment;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 原生 Metal Legacy Iris / OptiFine 多 Pass 執行期打包物件。
 * 持有原生 {@code MetalityIrisPackHandle}、自訂運算式評估器 {@link IrisExpressionEvaluator}
 * 與所有編譯完成的 {@code MTLLibrary} / Pipeline 統計資訊。
 */
public final class LegacyIrisRuntimePack implements AutoCloseable {

    // GBuffer slot constants matching native/src/iris_pipeline_executor.mm kFallbacks[]
    public static final int SLOT_BASIC          = 0;
    public static final int SLOT_SKYBASIC       = 1;
    public static final int SLOT_SKYTEXTURED    = 2;
    public static final int SLOT_CLOUDS         = 3;
    public static final int SLOT_TERRAIN        = 4;
    public static final int SLOT_TEXTURED       = 5;
    public static final int SLOT_TEXTURED_LIT   = 6;
    public static final int SLOT_ENTITIES       = 7;
    public static final int SLOT_BLOCK          = 8;
    public static final int SLOT_HAND           = 9;
    public static final int SLOT_WATER          = 10;
    public static final int SLOT_WEATHER        = 11;
    public static final int SLOT_SPIDEREYES     = 12;
    public static final int SLOT_ARMOR_GLINT    = 13;
    public static final int SLOT_BEACONBEAM     = 14;
    public static final int SLOT_DAMAGEDBLOCK   = 15;
    public static final int SLOT_LINE           = 16;
    public static final int SLOT_TERRAIN_SOLID  = 17;
    public static final int SLOT_TERRAIN_CUTOUT = 18;
    public static final int SLOT_ENTITIES_GLOW  = 19;
    public static final int SLOT_ENTITIES_TRANS = 20;
    public static final int SLOT_BLOCK_TRANS    = 21;
    // Distant Horizons programs. They draw with their own depth and have no fallback.
    public static final int SLOT_DH_TERRAIN     = 22;
    public static final int SLOT_DH_WATER       = 23;

    private final MetalGpuDevice gpuDevice;
    private final MemorySegment nativePackHandle;
    private final IrisPackConfig config;
    private final IrisExpressionEvaluator expressionEvaluator;
    private final List<Long> compiledLibraryHandles;
    private final int shadowResolution;
    private final float shadowDistance;
    private final float shadowMapBias;
    private final float sunPathRotation;
    private final int compiledGbufferPasses;
    private final int compiledDeferredPasses;
    private final int compiledCompositePasses;
    private final int compiledFinalPasses;
    private final int compiledShadowPasses;
    private final int failedPasses;
    private final int inlinedSamplersTotal;
    private final int relaxedFp16DecorationsTotal;
    private final List<String> passCompileErrors;
    private final int waterBlockId;
    private final int aquaticPlantId;

    // A plant occupies the voxel, but its fluid surface belongs to a separate draw.
    // Only specialize packs that group aquatic plants under a shared material.
    static int sharedAquaticId(java.util.Map<String, Integer> ids) {
        if (ids == null) return 0;
        int id = ids.getOrDefault("seagrass", 0);
        if (id <= 0 || id > 0xffff) return 0;
        for (String key : java.util.List.of("tall_seagrass", "kelp", "kelp_plant")) {
            if (ids.getOrDefault(key, id) != id) return 0;
        }
        return id;
    }

    public int aquaticPlantId() { return aquaticPlantId; }
    private final AtomicBoolean closed = new AtomicBoolean(false);
    private volatile boolean dhTerrain;
    private volatile boolean dhWater;
    private boolean dhTerrainMoves;

    public LegacyIrisRuntimePack(
            MetalGpuDevice gpuDevice,
            MemorySegment nativePackHandle,
            IrisPackConfig config,
            IrisExpressionEvaluator expressionEvaluator,
            List<Long> compiledLibraryHandles,
            int shadowResolution,
            float shadowDistance,
            float shadowMapBias,
            float sunPathRotation,
            int compiledGbufferPasses,
            int compiledDeferredPasses,
            int compiledCompositePasses,
            int compiledFinalPasses,
            int failedPasses,
            int inlinedSamplersTotal,
            int relaxedFp16DecorationsTotal,
            List<String> passCompileErrors
    ) {
        this(
                gpuDevice, nativePackHandle, config, expressionEvaluator, compiledLibraryHandles,
                shadowResolution, shadowDistance, shadowMapBias, sunPathRotation,
                compiledGbufferPasses, compiledDeferredPasses, compiledCompositePasses, compiledFinalPasses,
                0, failedPasses, inlinedSamplersTotal, relaxedFp16DecorationsTotal, passCompileErrors
        );
    }

    public LegacyIrisRuntimePack(
            MetalGpuDevice gpuDevice,
            MemorySegment nativePackHandle,
            IrisPackConfig config,
            IrisExpressionEvaluator expressionEvaluator,
            List<Long> compiledLibraryHandles,
            int shadowResolution,
            float shadowDistance,
            float shadowMapBias,
            float sunPathRotation,
            int compiledGbufferPasses,
            int compiledDeferredPasses,
            int compiledCompositePasses,
            int compiledFinalPasses,
            int compiledShadowPasses,
            int failedPasses,
            int inlinedSamplersTotal,
            int relaxedFp16DecorationsTotal,
            List<String> passCompileErrors
    ) {
        this.gpuDevice = gpuDevice;
        this.nativePackHandle = nativePackHandle;
        this.config = config;
        this.expressionEvaluator = expressionEvaluator;
        this.compiledLibraryHandles = List.copyOf(compiledLibraryHandles);
        this.shadowResolution = shadowResolution;
        this.shadowDistance = shadowDistance;
        this.shadowMapBias = shadowMapBias;
        this.sunPathRotation = sunPathRotation;
        this.compiledGbufferPasses = compiledGbufferPasses;
        this.compiledDeferredPasses = compiledDeferredPasses;
        this.compiledCompositePasses = compiledCompositePasses;
        this.compiledFinalPasses = compiledFinalPasses;
        this.compiledShadowPasses = compiledShadowPasses;
        this.failedPasses = failedPasses;
        this.inlinedSamplersTotal = inlinedSamplersTotal;
        this.relaxedFp16DecorationsTotal = relaxedFp16DecorationsTotal;
        this.passCompileErrors = List.copyOf(passCompileErrors);
        int wId = -1;
        if (config != null && config.blockIdMap() != null) {
            Integer v = config.blockIdMap().get("water");
            if (v != null && v > 0) wId = v;
        }
        this.waterBlockId = wId;
        this.aquaticPlantId = sharedAquaticId(config == null ? null : config.blockIdMap());
    }

    public boolean isReady() {
        return !closed.get()
                && nativePackHandle != null
                && !nativePackHandle.equals(MemorySegment.NULL)
                && compiledFinalPasses > 0
                && compiledGbufferPasses > 0;
    }

    public IrisPackConfig config() {
        return config;
    }

    public IrisExpressionEvaluator expressionEvaluator() {
        return expressionEvaluator;
    }

    public int shadowResolution() {
        return shadowResolution;
    }

    public float shadowDistance() {
        return shadowDistance;
    }

    public float shadowMapBias() {
        return shadowMapBias;
    }

    public float sunPathRotation() {
        return sunPathRotation;
    }

    public int compiledGbufferPasses() {
        return compiledGbufferPasses;
    }

    public int compiledDeferredPasses() {
        return compiledDeferredPasses;
    }

    public int compiledCompositePasses() {
        return compiledCompositePasses;
    }

    public int compiledFinalPasses() {
        return compiledFinalPasses;
    }

    public int compiledShadowPasses() {
        return compiledShadowPasses;
    }

    public int waterBlockId() {
        return waterBlockId;
    }

    public boolean hasShadowShader() {
        return isReady() && gpuDevice.ffm().irisPackHasShadowShader(nativePackHandle);
    }

    public int totalCompiledPasses() {
        return compiledGbufferPasses + compiledDeferredPasses + compiledCompositePasses + compiledFinalPasses + compiledShadowPasses;
    }

    public int failedPasses() {
        return failedPasses;
    }

    public int inlinedSamplersTotal() {
        return inlinedSamplersTotal;
    }

    public int relaxedFp16DecorationsTotal() {
        return relaxedFp16DecorationsTotal;
    }

    public List<String> passCompileErrors() {
        return passCompileErrors;
    }

    public List<Long> compiledLibraryHandles() {
        return compiledLibraryHandles;
    }

    public boolean frameBegin(MemorySegment optRtScene, int screenW, int screenH, MemorySegment frameUniforms2192) {
        if (closed.get() || !isReady()) return false;
        gpuDevice.ensureFrameStarted();
        return gpuDevice.ffm().irisFrameBegin(
                gpuDevice.nativeContext(), nativePackHandle, optRtScene, screenW, screenH, frameUniforms2192
        );
    }

    public boolean gbufferBeginDraw(
            int gbufferSlot,
            int depthCompare,
            boolean depthWrite,
            int cullMode,
            boolean solidHsr,
            int drawBlendMode,
            MemorySegment drawUniforms512,
            long vb0Buf,
            long vb0Off,
            long vb1Buf,
            long vb1Off,
            long gtexture,
            long gtexSamp,
            long lightmap,
            long lmSamp,
            long overlayTex
    ) {
        if (closed.get() || !isReady()) return false;
        return gpuDevice.ffm().irisGbufferBeginDraw(
                gpuDevice.nativeContext(), nativePackHandle,
                gbufferSlot, depthCompare, depthWrite, cullMode, solidHsr, drawBlendMode,
                drawUniforms512, vb0Buf, vb0Off, vb1Buf, vb1Off,
                gtexture, gtexSamp, lightmap, lmSamp, overlayTex
        );
    }

    public boolean executeDeferred() {
        if (closed.get() || !isReady()) return false;
        return gpuDevice.ffm().irisExecuteDeferred(gpuDevice.nativeContext(), nativePackHandle);
    }

    public boolean shadowBeginDraw(
            boolean solidHsr,
            int cullMode,
            MemorySegment drawUniforms496,
            long vb0Buf,
            long vb0Off,
            long vb1Buf,
            long vb1Off,
            long gtexture,
            long gtexSamp,
            long lightmap,
            long lmSamp
    ) {
        if (closed.get() || !isReady()) return false;
        return gpuDevice.ffm().irisShadowBeginDraw(
                gpuDevice.nativeContext(), nativePackHandle,
                solidHsr, cullMode, drawUniforms496,
                vb0Buf, vb0Off, vb1Buf, vb1Off,
                gtexture, gtexSamp, lightmap, lmSamp
        );
    }

    public void shadowSnapshotOpaque() {
        if (closed.get() || !isReady()) return;
        gpuDevice.ffm().irisShadowSnapshotOpaque(gpuDevice.nativeContext(), nativePackHandle);
    }

    public void shadowEnd() {
        if (closed.get() || !isReady()) return;
        gpuDevice.ffm().irisShadowEnd(gpuDevice.nativeContext(), nativePackHandle);
    }

    /** Called by the loader when Distant Horizons programs were compiled. Turns on the DH depth textures. */
    void enableDistantHorizons(boolean terrain, boolean water, boolean terrainMoves) {
        dhTerrainMoves = terrainMoves;
        dhTerrain = terrain;
        dhWater = water;
        if (terrain && nativePackHandle != null && !nativePackHandle.equals(MemorySegment.NULL)) {
            gpuDevice.ffm().irisDhSetActive(nativePackHandle, true);
        }
    }

    /** The pack has a dh_terrain program, so Distant Horizons terrain can be drawn through it. */
    public boolean hasDhTerrain() {
        return dhTerrain && isReady();
    }

    /** The pack draws far terrain away from its true place, so what is off screen cannot be told from its position. */
    public boolean movesDhTerrain() {
        return dhTerrainMoves;
    }

    public boolean hasDhWater() {
        return dhWater && isReady();
    }

    /** Freezes the opaque Distant Horizons depth as dhDepthTex1. */
    public void dhSnapshotOpaque() {
        if (closed.get() || !isReady() || !dhTerrain) return;
        gpuDevice.ffm().irisDhSnapshotOpaque(gpuDevice.nativeContext(), nativePackHandle);
    }

    /** Resets Distant Horizons depth to the far plane after a failed DH pass, so composites ignore its colours. */
    public void dhClearDepth() {
        if (closed.get() || !isReady() || !dhTerrain) return;
        gpuDevice.ffm().irisDhClearDepth(gpuDevice.nativeContext(), nativePackHandle);
    }

    /** Issues an indexed draw into the encoder the last gbufferBeginDraw opened. */
    public void drawIndexed(long indexBuffer, long indexByteOffset, int indexCount, boolean indexIsU16) {
        if (closed.get() || !isReady()) return;
        gpuDevice.ffm().cmdDrawIndexedInstanced(gpuDevice.nativeContext(), indexBuffer, indexByteOffset,
                indexCount, indexIsU16, 1, 0, 0);
    }

    public boolean executeCompositeAndFinal(long inoutMainColorHandle, long optMainDepthHandle) {
        if (closed.get() || !isReady()) return false;
        gpuDevice.ensureFrameStarted();
        return gpuDevice.ffm().irisExecuteCompositeAndFinal(
                gpuDevice.nativeContext(), nativePackHandle, inoutMainColorHandle, optMainDepthHandle
        );
    }

    public void uploadBlockIdGrid(int originX, int originY, int originZ, MemorySegment ids256x128x256) {
        if (closed.get() || nativePackHandle == null || nativePackHandle.equals(MemorySegment.NULL)) return;
        gpuDevice.ffm().irisPackUploadBlockIdGrid(
                gpuDevice.nativeContext(), nativePackHandle, originX, originY, originZ, ids256x128x256
        );
    }

    public void uploadBlockIdGrid(int originX, int originY, int originZ, short[] ids256x128x256) {
        if (closed.get() || nativePackHandle == null || nativePackHandle.equals(MemorySegment.NULL)) return;
        gpuDevice.ffm().irisPackUploadBlockIdGrid(
                gpuDevice.nativeContext(), nativePackHandle, originX, originY, originZ, ids256x128x256
        );
    }

    @Override
    public void close() {
        if (closed.compareAndSet(false, true)) {
            if (nativePackHandle != null && !nativePackHandle.equals(MemorySegment.NULL)) {
                gpuDevice.ffm().irisPackDestroy(nativePackHandle);
            }
        }
    }
}
