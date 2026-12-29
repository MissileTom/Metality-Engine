package dev.metality.shader;

import dev.metality.api.shader.ShaderPackFormat;
import dev.metality.api.shader.ShaderPackOption;
import dev.metality.api.shader.ShaderPackProfile;
import dev.metality.api.shader.ShaderPackService;
import dev.metality.backend.MetalGpuDevice;
import dev.metality.backend.MetalGpuTexture;
import dev.metality.nativebridge.MetalityFFM;
import dev.metality.shader.LiveShaderComposer.ComposerParams;
import dev.metality.shader.legacy.IrisPropertiesAndOptionParser.IrisPackConfig;
import dev.metality.shader.legacy.LegacyIrisPackLoader;
import dev.metality.shader.legacy.LegacyIrisRuntimePack;
import dev.metality.shader.legacy.PreparedPackCache;
import dev.metality.shader.legacy.ShaderPackArchive;
import java.lang.foreign.MemorySegment;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 雙軌光影統一調度器：
 * <ul>
 *   <li>Track A ({@link ShaderPackFormat#APERTURE_TS})：原生 {@code pack.ts + Slang-to-MSL} 次世代光影包。</li>
 *   <li>Track B ({@link ShaderPackFormat#LEGACY_IRIS_GLSL})：市面相容 {@code Iris / OptiFine} 目錄或 {@code .zip} 光影包。</li>
 * </ul>
 */
public final class UnifiedShaderPackManager implements ShaderPackService, AutoCloseable {

    private static final Logger LOGGER = LoggerFactory.getLogger(UnifiedShaderPackManager.class);

    private final MetalGpuDevice gpuDevice;
    private final AperturePackManager apertureManager;
    private final LiveShaderComposer liveComposer;

    private volatile ShaderPackFormat activeFormat = ShaderPackFormat.UNKNOWN;
    private volatile ActivePackInfo activeLegacyInfo;
    private volatile LegacyIrisRuntimePack activeLegacyPack;
    private volatile List<ShaderPackOption> activeOptions = List.of();
    private volatile List<ShaderPackProfile> activeProfiles = List.of();

    private final PreparedPackCache preparedText = new PreparedPackCache();
    private int legacyDimension;
    private Thread warmUp;
    private Path lastPackPath;
    private int lastWidth;
    private int lastHeight;
    private float lastScale;
    private Map<String, String> lastOverrides = new LinkedHashMap<>();

    public UnifiedShaderPackManager(MetalGpuDevice gpuDevice) {
        this.gpuDevice = gpuDevice;
        this.apertureManager = new AperturePackManager(gpuDevice);
        this.liveComposer = new LiveShaderComposer(gpuDevice);
    }

    @Override
    public ActivePackInfo loadPack(
            Path packRootDir,
            int screenWidth,
            int screenHeight,
            float internalScale
    ) {
        return loadPack(packRootDir, screenWidth, screenHeight, internalScale, Map.of());
    }

    @Override
    public synchronized ActivePackInfo loadPack(
            Path packRootOrZip,
            int screenWidth,
            int screenHeight,
            float internalScale,
            Map<String, String> optionOverrides
    ) {
        Map<String, String> requested = optionOverrides == null
                ? new LinkedHashMap<>() : new LinkedHashMap<>(optionOverrides);
        // An explicit load or reload always reads the pack again. Only dimension changes reuse text.
        stopWarmUp();
        preparedText.clear();
        ActivePackInfo loaded = loadCandidate(packRootOrZip, screenWidth, screenHeight, internalScale, requested, legacyDimension);
        this.lastPackPath = packRootOrZip;
        this.lastWidth = screenWidth;
        this.lastHeight = screenHeight;
        this.lastScale = internalScale;
        this.lastOverrides = requested;
        if (activeLegacyPack != null) startWarmUp();
        return loaded;
    }

    /** Only publish the new dimension once all of its legacy programs have compiled. */
    public synchronized void selectLegacyDimension(int dimension, int width, int height) {
        if (activeLegacyPack == null || dimension == legacyDimension) return;
        loadCandidate(lastPackPath, width, height, lastScale, lastOverrides, dimension);
        legacyDimension = dimension;
        lastWidth = width;
        lastHeight = height;
    }

    private ActivePackInfo loadCandidate(Path packRootOrZip, int screenWidth, int screenHeight,
                                         float internalScale, Map<String, String> requested, int dimension) {
        if (Files.exists(packRootOrZip.resolve("pack.ts"))) {
            ShaderPackCompatibility.verifyOrThrow(packRootOrZip, ShaderPackFormat.APERTURE_TS);
            ActivePackInfo rawInfo = apertureManager.loadPack(
                    packRootOrZip, screenWidth, screenHeight, internalScale, requested);
            closeActiveLegacyPack();
            this.activeLegacyInfo = null;
            this.activeOptions = apertureManager.activePackOptions();
            this.activeProfiles = apertureManager.activePackProfiles();
            this.activeFormat = ShaderPackFormat.APERTURE_TS;
            this.liveComposer.updateParams(ComposerParams.defaults());
            return rawInfo;
        }

        if (ShaderPackArchive.looksLikeLegacyIrisPack(packRootOrZip)) {
            ShaderPackCompatibility.verifyOrThrow(packRootOrZip, ShaderPackFormat.LEGACY_IRIS_GLSL);
            var loaded = LegacyIrisPackLoader.load(
                    gpuDevice, packRootOrZip, screenWidth, screenHeight, internalScale, requested, dimension,
                    preparedText
            );
            apertureManager.unloadPack();
            closeActiveLegacyPack();
            this.activeLegacyInfo = loaded.info();
            this.activeLegacyPack = loaded.runtimePack();
            this.activeOptions = loaded.options();
            this.activeProfiles = loaded.profiles();
            this.activeFormat = ShaderPackFormat.LEGACY_IRIS_GLSL;
            this.liveComposer.updateParams(loaded.composerParams());
            return loaded.info();
        }

        throw new IllegalArgumentException(
                "Unrecognized shader pack format at " + packRootOrZip
                        + " (expected Aperture pack.ts or Iris/OptiFine shaders/ directory/.zip)");
    }

    @Override
    public synchronized ActivePackInfo reloadActivePack() {
        if (lastPackPath == null) {
            throw new IllegalStateException("No shader pack has been loaded yet");
        }
        return loadPack(lastPackPath, lastWidth, lastHeight, lastScale, lastOverrides);
    }

    @Override
    public synchronized void unloadPack() {
        stopWarmUp();
        apertureManager.unloadPack();
        closeActiveLegacyPack();
        preparedText.clear();
        this.activeLegacyInfo = null;
        this.activeOptions = List.of();
        this.activeProfiles = List.of();
        this.activeFormat = ShaderPackFormat.UNKNOWN;
    }

    /** Prepares and translates the other dimensions' shader text on one quiet thread, so the first visit finds it ready. */
    private void startWarmUp() {
        var spi = gpuDevice.glslTranspilerSpi().orElse(null);
        if (spi == null || !spi.supportsConcurrentTranslation()) return;
        Path pack = lastPackPath;
        Map<String, String> options = Map.copyOf(lastOverrides);
        int current = legacyDimension;
        warmUp = Thread.ofPlatform().daemon().name("Metality dimension warm-up").priority(Thread.MIN_PRIORITY).unstarted(() -> {
            for (int dimension : new int[] {0, -1, 1}) {
                if (dimension == current) continue;
                try {
                    LegacyIrisPackLoader.warmUp(pack, options, dimension, preparedText, spi,
                            () -> !Thread.currentThread().isInterrupted());
                } catch (Exception e) {
                    // The visit itself reports a broken dimension. Nothing incomplete was stored.
                    LOGGER.debug("Warm-up of dimension {} stopped", dimension, e);
                }
            }
        });
        warmUp.start();
    }

    private void stopWarmUp() {
        if (warmUp != null) warmUp.interrupt();
    }

    public void awaitWarmUp() throws InterruptedException {
        if (warmUp != null) warmUp.join();
    }

    private void closeActiveLegacyPack() {
        if (this.activeLegacyPack != null) {
            this.activeLegacyPack.close();
            this.activeLegacyPack = null;
        }
    }

    @Override
    public Optional<ActivePackInfo> activePackInfo() {
        if (activeFormat == ShaderPackFormat.APERTURE_TS) {
            return apertureManager.activePackInfo().map(raw -> new ActivePackInfo(
                    raw.packName(),
                    raw.totalPasses(),
                    raw.fusedGroups(),
                    raw.memorylessTextures(),
                    raw.declaredTextures(),
                    raw.compiledPsos(),
                    raw.savedDramBytesPerFrame(),
                    raw.hardwareRayTracingEnabled(),
                    raw.edrEnabled(),
                    ShaderPackFormat.APERTURE_TS
            ));
        }
        return Optional.ofNullable(activeLegacyInfo);
    }

    @Override
    public synchronized Optional<Path> activePackPath() {
        if (activeFormat == ShaderPackFormat.UNKNOWN) {
            return Optional.empty();
        }
        return Optional.ofNullable(lastPackPath);
    }

    @Override
    public List<ShaderPackOption> activePackOptions() {
        return activeOptions;
    }

    @Override
    public List<ShaderPackProfile> activePackProfiles() {
        return activeProfiles;
    }

    public synchronized Map<String, String> currentOptionOverrides() {
        return Map.copyOf(lastOverrides);
    }

    @Override
    public synchronized ActivePackInfo applyProfile(String profileName) {
        if (lastPackPath == null) {
            throw new IllegalStateException("No active shader pack to apply profile onto");
        }
        ShaderPackProfile match = activeProfiles.stream()
                .filter(p -> p.name().equalsIgnoreCase(profileName))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Unknown shader pack profile: " + profileName));
        Map<String, String> next = new LinkedHashMap<>(match.optionOverrides());
        if (activeFormat == ShaderPackFormat.APERTURE_TS) {
            ActivePackInfo updated = apertureManager.applyProfile(profileName);
            this.lastOverrides = next;
            this.activeOptions = apertureManager.activePackOptions();
            return updated;
        }
        return loadPack(lastPackPath, lastWidth, lastHeight, lastScale, next);
    }

    @Override
    public synchronized ActivePackInfo resetOptions() {
        if (lastPackPath == null) {
            throw new IllegalStateException("No active shader pack to reset options");
        }
        if (activeFormat == ShaderPackFormat.APERTURE_TS) {
            ActivePackInfo updated = apertureManager.resetOptions();
            this.lastOverrides = new LinkedHashMap<>();
            this.activeOptions = apertureManager.activePackOptions();
            return updated;
        }
        return loadPack(lastPackPath, lastWidth, lastHeight, lastScale, Map.of());
    }

    @Override
    public synchronized ActivePackInfo updateOptions(Map<String, String> optionOverrides) {
        if (lastPackPath == null) {
            throw new IllegalStateException("No active shader pack to update options");
        }
        Map<String, String> merged = new LinkedHashMap<>(lastOverrides);
        if (optionOverrides != null) {
            merged.putAll(optionOverrides);
        }
        if (activeFormat == ShaderPackFormat.APERTURE_TS) {
            ActivePackInfo updated = apertureManager.updateOptions(optionOverrides);
            this.lastOverrides = merged;
            this.activeOptions = apertureManager.activePackOptions();
            return updated;
        }
        return loadPack(lastPackPath, lastWidth, lastHeight, lastScale, merged);
    }

    public void setTranslucentLayer(MetalGpuTexture translucentColor, MetalGpuTexture translucentDepth) {
        if (activeFormat == ShaderPackFormat.APERTURE_TS) {
            apertureManager.setTranslucentLayer(translucentColor, translucentDepth);
        }
    }

    public boolean executeWorldPipeline(
            MemorySegment optRtSceneHandle,
            MetalGpuTexture sceneColor,
            MetalGpuTexture sceneDepth,
            MetalityFFM.WorldFrameUniforms frame
    ) {
        if (activeFormat == ShaderPackFormat.APERTURE_TS) {
            return apertureManager.executeActivePack(optRtSceneHandle, sceneColor, sceneDepth, frame);
        }
        if (activeFormat == ShaderPackFormat.LEGACY_IRIS_GLSL) {
            if (isLegacyIrisRuntimeReady()) {
                return activeLegacyPack.executeCompositeAndFinal(
                        sceneColor.handle(),
                        sceneDepth != null ? sceneDepth.handle() : 0L
                );
            }
            return liveComposer.execute(
                    sceneColor,
                    sceneDepth,
                    frame.invProj16(),
                    frame.viewRot16(),
                    frame.proj16(),
                    frame.sunWorldDir4()[0],
                    frame.sunWorldDir4()[1],
                    frame.sunWorldDir4()[2],
                    frame.skyColor4()[0],
                    frame.skyColor4()[1],
                    frame.skyColor4()[2],
                    frame.timeSeconds(),
                    frame.rainStrength(),
                    true
            );
        }
        return false;
    }

    public boolean isLegacyIrisRuntimeReady() {
        return activeFormat == ShaderPackFormat.LEGACY_IRIS_GLSL
                && activeLegacyPack != null
                && activeLegacyPack.isReady();
    }

    public LegacyIrisRuntimePack activeLegacyPack() {
        return activeLegacyPack;
    }

    public IrisPackConfig activeLegacyConfig() {
        return activeLegacyPack != null ? activeLegacyPack.config() : null;
    }

    public LiveShaderComposer liveComposer() {
        return liveComposer;
    }

    public ShaderPackFormat activeFormat() {
        return activeFormat;
    }

    public boolean isDisableShadeEnabled() {
        return activeFormat == ShaderPackFormat.APERTURE_TS && apertureManager.isDisableShadeEnabled();
    }

    public boolean isWaterShaderEnabled() {
        return activeFormat == ShaderPackFormat.APERTURE_TS && apertureManager.isWaterShaderEnabled();
    }

    public double lastGpuFrameTimeMs() {
        return apertureManager.lastGpuFrameTimeMs();
    }

    public float recommendedThermalScale() {
        return apertureManager.recommendedThermalScale();
    }

    @Override
    public void close() {
        stopWarmUp();
        try {
            awaitWarmUp(); // it may be inside the native translator
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        closeActiveLegacyPack();
        liveComposer.close();
        apertureManager.close();
    }
}
