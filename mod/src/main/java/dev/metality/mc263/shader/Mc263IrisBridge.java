package dev.metality.mc263.shader;

import com.mojang.blaze3d.pipeline.RenderTarget;
import dev.metality.backend.MetalGpuTexture;
import dev.metality.impl.DefaultMetalityEngine;
import dev.metality.mc263.dh.DhBridge;
import dev.metality.mc263.mixin.GameRendererAccessor;
import dev.metality.mc263.renderpearl.MetalDeviceBackend;
import dev.metality.mc263.renderpearl.MetalPearlBuffer;
import dev.metality.mc263.renderpearl.MetalPearlSampler;
import dev.metality.mc263.renderpearl.MetalPearlTexture;
import dev.metality.mc263.renderpearl.MetalPearlTextureView;
import dev.metality.mc263.renderpearl.MetalRenderPipeline;
import dev.metality.mc263.world.Mc263ChunkAdapter;
import dev.metality.nativebridge.MetalityFFM;
import dev.metality.shader.legacy.DistantHorizonsSupport;
import dev.metality.shader.legacy.IrisExpressionEvaluator;
import dev.metality.shader.legacy.IrisPropertiesAndOptionParser.IrisPackConfig;
import dev.metality.shader.legacy.IrisUniformLayout;
import dev.metality.shader.legacy.LegacyIrisRuntimePack;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.nio.ByteOrder;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.tags.BiomeTags;
import dev.metality.shader.legacy.IrisBiomeIds;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.BlockItem;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.client.renderer.state.level.SkyRenderState;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3f;
import org.joml.Vector3fc;
import org.joml.Vector4f;
import org.joml.Vector4fc;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Minecraft 26.3 RenderPearl 與原生 Metal Legacy Iris 多 Pass 執行期之間的高效能即時橋接層。
 */
public final class Mc263IrisBridge {

    private static final Logger LOGGER = LoggerFactory.getLogger("Metality/IrisBridge");

    private static final int GRID_X = 256;
    private static final int GRID_Y = 128;
    private static final int GRID_Z = 256;
    private static final long GRID_BYTES = (long) GRID_X * GRID_Y * GRID_Z * 2L;

    // Frame UBO byte offsets matching IrisUniformLayout & MetalityIrisFrameUniforms (2192B)
    private static final long OFF_GBUF_MV        = 0L;
    private static final long OFF_GBUF_MV_INV    = 64L;
    private static final long OFF_GBUF_PROJ      = 128L;
    private static final long OFF_GBUF_PROJ_INV  = 192L;
    private static final long OFF_GBUF_PREV_MV   = 256L;
    private static final long OFF_GBUF_PREV_PROJ = 320L;
    private static final long OFF_SHAD_MV        = 384L;
    private static final long OFF_SHAD_MV_INV    = 448L;
    private static final long OFF_SHAD_PROJ      = 512L;
    private static final long OFF_SHAD_PROJ_INV  = 576L;
    private static final long OFF_GBUF_MVP       = 640L;
    private static final long OFF_END_FLASH      = 704L; // first column of reservedMat0
    private static final IrisEndFlash END_FLASH = new IrisEndFlash();
    private static final long OFF_CAMPOS_FTC     = 768L;
    private static final long OFF_PREVCAM_FT     = 784L;
    private static final long OFF_SUNPOS_ANG     = 800L;
    private static final long OFF_MOONPOS_ANG    = 816L;
    private static final long OFF_SHLIGHT_RAIN   = 832L;
    private static final long OFF_UPPOS_WET      = 848L;
    private static final long OFF_SKY_ASPECT     = 864L;
    private static final long OFF_FOG_START      = 880L;
    private static final long OFF_FOG_PARAMS     = 896L;
    private static final long OFF_VIEW_PARAMS    = 912L;
    private static final long OFF_STATUS_PARAMS  = 928L;
    private static final long OFF_LOOK_MOOD      = 944L;
    private static final long OFF_EYEPOS_CLOUDH  = 960L;
    private static final long OFF_RELEYE_CENTERD = 976L;
    private static final long OFF_CAMFRACT_RAINF = 992L;
    private static final long OFF_PREVCAMF_THUND = 1008L;
    private static final long OFF_LIGHTNING      = 1024L;
    private static final long OFF_EXTRA_FLOAT0   = 1040L;
    private static final long OFF_INT0           = 1056L;
    private static final long OFF_INT1           = 1072L;
    private static final long OFF_INT2           = 1088L;
    private static final long OFF_INT3           = 1104L;
    private static final long OFF_CAM_INT        = 1120L;
    private static final long OFF_PREV_CAM_INT   = 1136L;
    private static final long OFF_VOXEL_INFO     = 1152L;
    private static final long OFF_CUSTOM_U       = 1168L;

    // Draw UBO byte offsets matching IrisUniformLayout & MetalityIrisDrawUniforms (512B)
    private static final long DRAW_OFF_MV        = 0L;
    private static final long DRAW_OFF_PROJ      = 64L;
    private static final long DRAW_OFF_MVP       = 128L;
    private static final long DRAW_OFF_MV_INV    = 192L;
    private static final long DRAW_OFF_PROJ_INV  = 256L;
    private static final long DRAW_OFF_TEXMAT0   = 320L;
    private static final long DRAW_OFF_TEXMAT1   = 384L;
    private static final long DRAW_OFF_ENTCOL    = 448L;
    private static final long DRAW_OFF_CHK_ALPHA = 464L;
    private static final long DRAW_OFF_META      = 480L;
    private static final long DRAW_OFF_COLMOD    = 496L;

    private static final Arena PERSISTENT_ARENA = Arena.ofAuto();
    private static final MemorySegment FRAME_UBO = PERSISTENT_ARENA.allocate(IrisUniformLayout.FRAME_UBO_BYTES, 16);
    private static final MemorySegment DRAW_UBO = PERSISTENT_ARENA.allocate(IrisUniformLayout.DRAW_UBO_BYTES, 16);
    private static final MemorySegment BLOCK_ID_GRID = PERSISTENT_ARENA.allocate(GRID_BYTES, 16);

    private static final Matrix4f GBUF_MV = new Matrix4f();
    private static final Matrix4f GBUF_MV_INV = new Matrix4f();
    private static final Matrix4f GBUF_PROJ = new Matrix4f();
    private static final Matrix4f GBUF_PROJ_INV = new Matrix4f();
    private static final Matrix4f GBUF_PREV_MV = new Matrix4f();
    private static final Matrix4f GBUF_PREV_PROJ = new Matrix4f();
    private static final Matrix4f SHAD_MV = new Matrix4f();
    private static final Matrix4f SHAD_MV_INV = new Matrix4f();
    private static final Matrix4f SHAD_PROJ = new Matrix4f();
    private static final Matrix4f SHAD_PROJ_INV = new Matrix4f();
    private static final Matrix4f SHAD_MVP = new Matrix4f();
    private static final Matrix4f GBUF_MVP = new Matrix4f();
    private static final Matrix4f GAME_MV = new Matrix4f();
    private static final Matrix4f DRAW_MV = new Matrix4f();
    private static final Matrix4f DRAW_MV_INV = new Matrix4f();
    private static final Matrix4f DRAW_MVP = new Matrix4f();
    private static final Matrix4f SHADOW_DRAW_MV = new Matrix4f();
    private static final Matrix4f SHADOW_DRAW_MV_INV = new Matrix4f();
    private static final Matrix4f SHADOW_DRAW_MVP = new Matrix4f();
    private static final Matrix4f RAW_VIEW_ROT = new Matrix4f();
    private static final Matrix4f BOB_MAT = new Matrix4f();
    private static final com.mojang.blaze3d.vertex.PoseStack SCRATCH_POSE = new com.mojang.blaze3d.vertex.PoseStack();
    private static final Vector3f VEC_A = new Vector3f();
    private static final Vector3f VEC_B = new Vector3f();
    private static final Vector4f VEC4_TMP = new Vector4f();

    private static final float[] M16_GBUF_MV = new float[16];
    private static final float[] M16_GBUF_MV_INV = new float[16];
    private static final float[] M16_GBUF_PROJ = new float[16];
    private static final float[] M16_GBUF_PROJ_INV = new float[16];
    private static final float[] M16_PREV_MV = new float[16];
    private static final float[] M16_PREV_PROJ = new float[16];
    private static final float[] M16_SHAD_MV = new float[16];
    private static final float[] M16_SHAD_MV_INV = new float[16];
    private static final float[] M16_SHAD_PROJ = new float[16];
    private static final float[] M16_SHAD_PROJ_INV = new float[16];
    private static final float[] M16_SHAD_MVP = new float[16];
    private static final float[] M16_GBUF_MVP = new float[16];
    private static final float[] M16_DRAW_MV = new float[16];
    private static final float[] M16_DRAW_MV_INV = new float[16];
    private static final float[] M16_DRAW_MVP = new float[16];
    private static final float[] M16_SHADOW_DRAW_MV = new float[16];
    private static final float[] M16_SHADOW_DRAW_MV_INV = new float[16];
    private static final float[] M16_SHADOW_DRAW_MVP = new float[16];
    private static final float[] M16_IDENTITY = {
            1, 0, 0, 0,
            0, 1, 0, 0,
            0, 0, 1, 0,
            0, 0, 0, 1
    };
    // Exact Minecraft/Iris Lightmap texture matrix: uv * (1/256) + (1/32)
    private static final float[] M16_LIGHTMAP = {
            1.0f / 256.0f, 0.0f, 0.0f, 0.0f,
            0.0f, 1.0f / 256.0f, 0.0f, 0.0f,
            0.0f, 0.0f, 1.0f, 0.0f,
            1.0f / 32.0f, 1.0f / 32.0f, 0.0f, 1.0f
    };
    private static final float[] M16_TEX0 = new float[16];
    private static final float[] CUSTOM_U_FLAT = new float[256];

    private static volatile boolean legacyIrisPackLoaded = false;
    private static volatile boolean oldLightingDisabled = false;
    private static volatile boolean separateAoActive = false;
    private static volatile boolean loggedFirstEntityDraw = false;
    private static volatile boolean mainPassInterceptActive = false;
    private static volatile boolean shadowPassActive = false;
    private static volatile boolean opaqueCompleted = false;
    private static volatile long capturedMainColorHandle = 0L;
    private static volatile long capturedMainDepthHandle = 0L;
    private static volatile LegacyIrisRuntimePack activeFramePack = null;
    /** The pack of the last started frame. Entities are extracted before the next frame activates one. */
    private static volatile LegacyIrisRuntimePack shadowCasterPack = null;

    private static LegacyIrisRuntimePack rejectedSource;
    private static int rejectedDimension;
    private static boolean hasPrevFrame = false;
    private static double camX, camY, camZ;
    private static double prevCamX, prevCamY, prevCamZ;
    private static int camIntX, camIntY, camIntZ;
    private static int prevCamIntX, prevCamIntY, prevCamIntZ;
    private static float camFractX, camFractY, camFractZ;
    private static float smoothedWetness = 0.0f;
    private static final IrisCameraEffects.EyeLight BLOCK_LIGHT = new IrisCameraEffects.EyeLight();
    private static final IrisCameraEffects.EyeLight SKY_LIGHT = new IrisCameraEffects.EyeLight();
    private static boolean awaitingInitialBiome = true;
    private static final FrozenTimeOffset FROZEN_TIME = new FrozenTimeOffset();
    private static final IrisFrameClock FRAME_CLOCK = new IrisFrameClock();
    private static final boolean AUDIT = System.getenv("METALITY_IRIS_AUDIT") != null;
    private static int irisFrameCounter = 0;
    private static float lastVsSunX = 0.0f, lastVsSunY = 100.0f, lastVsSunZ = 0.0f;

    private static volatile boolean gridDirty = true;
    private static int gridOriginX = Integer.MIN_VALUE;
    private static int gridOriginY = Integer.MIN_VALUE;
    private static int gridOriginZ = Integer.MIN_VALUE;
    private static boolean gridPopulated = false;
    private static LegacyIrisRuntimePack lastGridPack = null;
    private static final MaterialSweep materialSweep = new MaterialSweep();
    private static java.lang.ref.WeakReference<ClientLevel> lastGridLevel = new java.lang.ref.WeakReference<>(null);

    private static final BridgeInputProvider INPUT_PROVIDER = new BridgeInputProvider();

    private Mc263IrisBridge() {}

    public static void setLegacyIrisPackLoaded(boolean loaded) {
        legacyIrisPackLoaded = loaded;
    }

    public static boolean isOldLightingDisabled() {
        return legacyIrisPackLoaded && oldLightingDisabled;
    }

    public static boolean isSeparateAoActive() {
        return legacyIrisPackLoaded && separateAoActive;
    }

    public static void setIrisLightingConfig(boolean disableOldLighting, boolean separateAo) {
        oldLightingDisabled = disableOldLighting;
        separateAoActive = separateAo;
    }

    public static void invalidatePackState() {
        FRAME_CLOCK.reset();
        END_FLASH.reset();
        BLOCK_LIGHT.reset();
        SKY_LIGHT.reset();
        irisFrameCounter = 0;
        awaitingInitialBiome = true;
        rejectedSource = null;
        legacyIrisPackLoaded = false;
        oldLightingDisabled = false;
        separateAoActive = false;
        loggedFirstEntityDraw = false;
        mainPassInterceptActive = false;
        shadowPassActive = false;
        opaqueCompleted = false;
        activeFramePack = null;
        shadowCasterPack = null;
        IrisEntityIds.reset();
        hasPrevFrame = false;
        gridDirty = true;
        gridPopulated = false;
        lastGridPack = null;
    }

    public static boolean isLegacyIrisActive() {
        return legacyIrisPackLoaded;
    }

    public static boolean isMainPassInterceptActive() {
        return mainPassInterceptActive && activeFramePack != null && activeFramePack.isReady();
    }

    public static boolean isShadowPassActive() {
        return shadowPassActive && mainPassInterceptActive && activeFramePack != null && activeFramePack.isReady();
    }

    public static boolean beginRealShadowPass() {
        shadowPassActive = drawsShadowMap();
        return shadowPassActive;
    }

    private static boolean drawsShadowMap() {
        LegacyIrisRuntimePack pack = activeFramePack;
        return mainPassInterceptActive && pack != null && pack.isReady() && pack.hasShadowShader()
                && !dimensionIsNonOverworld(Minecraft.getInstance().level);
    }

    /** Aims {@code sections} at this frame's sun or moon. False when the frame draws no shadow map. */
    public static boolean aimShadowSections(IrisShadowSections sections, CameraRenderState camera) {
        if (!drawsShadowMap()) return false;
        sections.set(camera.projectionMatrix, camera.viewRotationMatrix, SHAD_MV, activeFramePack.shadowDistance());
        return true;
    }

    private static boolean dimensionIsNonOverworld(ClientLevel level) {
        return level != null && level.dimension().equals(Level.NETHER);
    }

    public static void snapshotOpaqueShadowDepth() {
        LegacyIrisRuntimePack pack = activeFramePack;
        if (shadowPassActive && pack != null) {
            pack.shadowSnapshotOpaque();
        }
    }

    public static void endRealShadowPass() {
        shadowPassActive = false;
        LegacyIrisRuntimePack pack = activeFramePack;
        if (pack != null) {
            pack.shadowEnd();
        }
    }

    public static boolean shouldDisableVanillaClouds() {
        IrisPackConfig cfg = activePackConfig();
        return cfg != null && cfg.cloudsOff();
    }

    /** Whether Minecraft's dark screen corners, and its red world border warning with them, stay undrawn. */
    public static boolean shouldDisableVignette() {
        return hidesVignette(activePackConfig());
    }

    /** Whether Minecraft's blue water texture over the screen stays undrawn. */
    public static boolean shouldDisableUnderwaterOverlay() {
        return hidesUnderwaterOverlay(activePackConfig());
    }

    static boolean hidesVignette(IrisPackConfig activePack) {
        return activePack != null && !activePack.vignette();
    }

    static boolean hidesUnderwaterOverlay(IrisPackConfig activePack) {
        return activePack != null && !activePack.underwaterOverlay();
    }

    /** Returns the settings of the Iris pack that is drawing, or null when none is. */
    private static IrisPackConfig activePackConfig() {
        if (!legacyIrisPackLoaded) {
            return null;
        }
        Optional<MetalDeviceBackend> b = MetalDeviceBackend.activeInstance();
        if (b.isEmpty()) return null;
        DefaultMetalityEngine eng = b.get().publicEngine();
        return eng.isLegacyIrisRuntimeReady() ? eng.activeLegacyConfig() : null;
    }

    public static boolean isMainWorldRenderTarget(MetalGpuTexture colorTex) {
        return colorTex != null && capturedMainColorHandle != 0L && colorTex.handle() == capturedMainColorHandle;
    }

    public static boolean isMainWorldDepthTarget(MetalGpuTexture depthTex) {
        return depthTex != null && capturedMainDepthHandle != 0L && depthTex.handle() == capturedMainDepthHandle;
    }

    /**
     * Initiates a Legacy Iris frame before {@code LevelRenderer.render} draws any geometry.
     *
     * @return {@code true} if a Legacy Iris pack is active and captured the frame; {@code false} for vanilla/Aperture.
     */
    public static boolean onLevelRenderBegin(
            GameRenderer gameRenderer,
            LevelRenderState levelRenderState,
            CameraRenderState cameraRenderState,
            Vector4f fogColor
    ) {
        mainPassInterceptActive = false;
        opaqueCompleted = false;
        activeFramePack = null;

        if (Mc263ShaderRuntime.isStartupLoadedAndNotIris()) {
            return false;
        }
        Optional<MetalDeviceBackend> backendOpt = MetalDeviceBackend.activeInstance();
        if (backendOpt.isEmpty() || gameRenderer == null || levelRenderState == null || cameraRenderState == null) {
            return false;
        }
        MetalDeviceBackend backend = backendOpt.get();
        DefaultMetalityEngine engine = backend.publicEngine();
        RenderTarget mainTarget = gameRenderer.mainRenderTarget();
        if (mainTarget == null) {
            return false;
        }

        int width = Math.max(1, mainTarget.width);
        int height = Math.max(1, mainTarget.height);
        Mc263ShaderRuntime.ensureStartupShaderPackLoaded(backend, engine, width, height);

        if (!engine.isLegacyIrisRuntimeReady()) {
            return false;
        }
        var currentLevel = Minecraft.getInstance().level;
        if (currentLevel == null) return false;
        int target = currentLevel.dimension().equals(Level.NETHER) ? -1
                : currentLevel.dimension().equals(Level.END) ? 1 : 0;
        LegacyIrisRuntimePack pack = engine.activeLegacyPack();
        String folder = target < 0 ? "world-1/" : target > 0 ? "world1/" : "world0/";
        if (pack != null && !pack.config().worldPrefix().equals(folder)) {
            if (rejectedSource == pack && rejectedDimension == target) return false;
            backend.flushActiveRenderPass();
            try {
                engine.nativeShaders().selectLegacyDimension(target, width, height);
            } catch (RuntimeException failure) {
                rejectedSource = pack;
                rejectedDimension = target;
                LOGGER.error("Cannot activate legacy programs for world{}", target, failure);
                return false;
            }
            invalidatePackState();
            smoothedWetness = 0.0f;
            pack = engine.activeLegacyPack();
            if (pack == null || !pack.isReady() || !pack.config().worldPrefix().equals(folder)) return false;
            setIrisLightingConfig(!pack.config().oldLighting(), pack.config().separateAo());
            setLegacyIrisPackLoaded(true);
            LOGGER.info("Switched legacy Iris programs to world{}", target);
        }
        rejectedSource = null;
        if (pack == null || !pack.isReady()) {
            return false;
        }
        if (!(mainTarget.getColorTexture() instanceof MetalPearlTexture colorTex)) {
            return false;
        }
        capturedMainColorHandle = colorTex.nativeTexture().handle();
        capturedMainDepthHandle = (mainTarget.getDepthTexture() instanceof MetalPearlTexture dt)
                ? dt.nativeTexture().handle()
                : 0L;

        backend.flushActiveRenderPass();

        float effScale = backend.settingsConfig().getShaderRenderScale();
        if (backend.settingsConfig().isThermalAdaptiveScaling()) {
            effScale = Math.min(effScale, engine.telemetry().recommendedThermalRenderScale());
        }
        backend.metalDevice().setShaderRenderScale(effScale);

        ClientLevel level = Minecraft.getInstance().level;
        if (level != null) {
            Mc263ChunkAdapter.syncClientLevel(level);
        }

        long nowNs = System.nanoTime();
        FRAME_CLOCK.begin(nowNs);
        float frameTime = FRAME_CLOCK.delta();
        float frameTimeCounter = FRAME_CLOCK.elapsed();

        Matrix4f rawViewRot = cameraRenderState.viewRotationMatrix != null
                ? RAW_VIEW_ROT.set(cameraRenderState.viewRotationMatrix)
                : RAW_VIEW_ROT.identity();
        Matrix4f viewRot = GBUF_MV.set(rawViewRot);
        double rawCx = cameraRenderState.pos != null ? cameraRenderState.pos.x : 0.0;
        double rawCy = cameraRenderState.pos != null ? cameraRenderState.pos.y : 64.0;
        double rawCz = cameraRenderState.pos != null ? cameraRenderState.pos.z : 0.0;
        double eyeOffX = 0.0, eyeOffY = 0.0, eyeOffZ = 0.0;

        if (gameRenderer instanceof GameRendererAccessor gra) {
            SCRATCH_POSE.setIdentity();
            gra.metality$bobHurt(cameraRenderState, SCRATCH_POSE);
            if (Minecraft.getInstance().options.bobView().get()) {
                gra.metality$bobView(cameraRenderState, SCRATCH_POSE);
            }
            Matrix4f bobMat = BOB_MAT.set(SCRATCH_POSE.last().pose());
            Vector3f worldEye = IrisFrameGeometry.eyeOffset(bobMat, rawViewRot, VEC_B);
            eyeOffX = worldEye.x;
            eyeOffY = worldEye.y;
            eyeOffZ = worldEye.z;
            viewRot = IrisFrameGeometry.shaken(bobMat, rawViewRot, true, GBUF_MV);
        }

        double curCx = rawCx + eyeOffX;
        double curCy = rawCy + eyeOffY;
        double curCz = rawCz + eyeOffZ;
        if (!hasPrevFrame) {
            prevCamX = curCx;
            prevCamY = curCy;
            prevCamZ = curCz;
        } else {
            prevCamX = camX;
            prevCamY = camY;
            prevCamZ = camZ;
        }
        camX = curCx;
        camY = curCy;
        camZ = curCz;
        camIntX = (int) Math.floor(camX);
        camIntY = (int) Math.floor(camY);
        camIntZ = (int) Math.floor(camZ);
        prevCamIntX = (int) Math.floor(prevCamX);
        prevCamIntY = (int) Math.floor(prevCamY);
        prevCamIntZ = (int) Math.floor(prevCamZ);
        camFractX = (float) (camX - camIntX);
        camFractY = (float) (camY - camIntY);
        camFractZ = (float) (camZ - camIntZ);
        float prevCamFractX = (float) (prevCamX - prevCamIntX);
        float prevCamFractY = (float) (prevCamY - prevCamIntY);
        float prevCamFractZ = (float) (prevCamZ - prevCamIntZ);

        // Build OpenGL Standard-Z gbufferProjection from MC's Reversed-Z projectionMatrix
        float nearPlane = 0.05f;
        float farPlane = Math.max(64.0f, cameraRenderState.depthFar);
        if (cameraRenderState.projectionMatrix != null) {
            GBUF_PROJ.set(cameraRenderState.projectionMatrix);
        } else {
            GBUF_PROJ.identity().perspective((float) Math.toRadians(70.0), (float) width / height, nearPlane, farPlane);
        }
        GBUF_PROJ.m22(-(farPlane + nearPlane) / (farPlane - nearPlane));
        GBUF_PROJ.m32(-(2.0f * farPlane * nearPlane) / (farPlane - nearPlane));

        GBUF_MV_INV.set(viewRot).invert();
        GBUF_PROJ_INV.set(GBUF_PROJ).invert();
        GBUF_MVP.set(GBUF_PROJ).mul(GBUF_MV);
        if (!hasPrevFrame) {
            GBUF_PREV_MV.set(GBUF_MV);
            GBUF_PREV_PROJ.set(GBUF_PROJ);
        }

        // Celestial directions & sunAngle matching exact Iris convention:
        // MC celestialAngle has 0.0 = noon; Iris sunAngle has 0.0 = sunrise, 0.25 = noon, 0.5 = sunset, 0.75 = midnight
        SkyRenderState skyState = levelRenderState.skyRenderState;
        // SkyRenderState may retain the last Overworld sky when the vanilla sky pass is skipped.
        var mc = Minecraft.getInstance();
        var cameraEntity = mc.getCameraEntity();
        var probe = mc.gameRenderer.mainCamera().attributeProbe();
        float partial = levelRenderState.worldPartialTicks;
        float sunDegrees = probe.getValue(EnvironmentAttributes.SUN_ANGLE, partial);
        float moonDegrees = probe.getValue(EnvironmentAttributes.MOON_ANGLE, partial);
        float sunAngleNorm = IrisFrameGeometry.celestialAngle(sunDegrees);
        float shadowAngle = sunAngleNorm < .5f ? sunAngleNorm : IrisFrameGeometry.celestialAngle(moonDegrees);
        float rotRad = (float) Math.toRadians(pack.sunPathRotation());
        Vector3f sunWorld = IrisFrameGeometry.direction(sunDegrees, rotRad);
        Vector3f moonWorld = IrisFrameGeometry.direction(moonDegrees, rotRad);

        boolean sunAbove = sunAngleNorm < 0.5f;
        Vector3f lightWorld = sunAbove ? sunWorld : moonWorld;

        // Exact Iris ShadowMatrices convention (avoids zenith gimbal twist of lookAt)
        float shadowDist = pack.shadowDistance();
        float angLight = (shadowAngle - 0.25f) * (float) (2.0 * Math.PI);
        IrisFrameGeometry.shadow(SHAD_MV, SHAD_PROJ, shadowDist, angLight, rotRad, camX, camY, camZ);
        SHAD_MV_INV.set(SHAD_MV).invert();
        SHAD_PROJ_INV.set(SHAD_PROJ).invert();
        SHAD_MVP.set(SHAD_PROJ).mul(SHAD_MV);

        // View-space positions (* 100 matching OptiFine / Iris)
        GBUF_MV.transformDirection(sunWorld, VEC_A).mul(100.0f);
        float vsSunX = VEC_A.x, vsSunY = VEC_A.y, vsSunZ = VEC_A.z;
        lastVsSunX = vsSunX;
        lastVsSunY = vsSunY;
        lastVsSunZ = vsSunZ;
        GBUF_MV.transformDirection(moonWorld, VEC_A).mul(100.0f);
        float vsMoonX = VEC_A.x, vsMoonY = VEC_A.y, vsMoonZ = VEC_A.z;
        GBUF_MV.transformDirection(lightWorld, VEC_A).mul(100.0f);
        float vsLightX = VEC_A.x, vsLightY = VEC_A.y, vsLightZ = VEC_A.z;
        GBUF_MV.transformDirection(VEC_B.set(0.0f, 1.0f, 0.0f), VEC_A).mul(100.0f);
        float vsUpX = VEC_A.x, vsUpY = VEC_A.y, vsUpZ = VEC_A.z;
        if (AUDIT && irisFrameCounter % 60 == 0) {
            LOGGER.info("Iris camera sun={} {} {} moon={} {} {} angles={} {}",
                    vsSunX, vsSunY, vsSunZ, vsMoonX, vsMoonY, vsMoonZ, sunDegrees, moonDegrees);
        }

        // Atmosphere, fog & environment
        int dimensionId = 0;
        if (level != null) {
            if (level.dimension().equals(Level.NETHER)) dimensionId = -1;
            else if (level.dimension().equals(Level.END)) dimensionId = 1;
        } else if (skyState != null && skyState.skybox != null) {
            if (skyState.skybox == DimensionType.Skybox.END) dimensionId = 1;
            else if (skyState.skybox == DimensionType.Skybox.NONE) dimensionId = -1;
        }

        // Particle Rain can suppress the vanilla precipitation pass in a storm.
        // Iris samples the level, independently of whether that pass has any geometry.
        float rainStrength = (dimensionId == 0 && level != null)
                ? Math.clamp(level.getRainLevel(1.0f), 0.0f, 1.0f)
                : 0.0f;
        float thunderStrength = (dimensionId == 0 && level != null)
                ? Math.clamp(level.getThunderLevel(1.0f), 0.0f, 1.0f)
                : 0.0f;
        // Effective half-lives in seconds measured on the 26.4.1 Iris reference.
        float halfLife = rainStrength > smoothedWetness ? 30.0f : 20.0f;
        smoothedWetness += (rainStrength - smoothedWetness)
                * (float) -Math.expm1(-Math.log(2.0) * frameTime / halfLife);

        Vector3fc sky = level != null && cameraEntity != null
                ? probe.getValue(EnvironmentAttributes.SKY_COLOR, partial) : null;
        float skyR = sky == null ? 0f : sky.x();
        float skyG = sky == null ? 0f : sky.y();
        float skyB = sky == null ? 0f : sky.z();
        float fogR = fogColor != null ? fogColor.x() : skyR;
        float fogG = fogColor != null ? fogColor.y() : skyG;
        float fogB = fogColor != null ? fogColor.z() : skyB;
        float fogStart = (cameraRenderState.fogData != null) ? cameraRenderState.fogData.environmentalStart : farPlane * 0.65f;
        float fogEnd = (cameraRenderState.fogData != null) ? cameraRenderState.fogData.environmentalEnd : farPlane;

        int isEyeInWater = 0;
        if (cameraRenderState.fogType == FogType.WATER) isEyeInWater = 1;
        else if (cameraRenderState.fogType == FogType.LAVA) isEyeInWater = 2;
        else if (cameraRenderState.fogType == FogType.POWDER_SNOW) isEyeInWater = 3;

        var localCamera = cameraEntity instanceof net.minecraft.client.player.LocalPlayer player ? player : null;
        float waterVision = isEyeInWater == 1 && localCamera != null ? localCamera.getWaterVision() : 0f;
        float fogDensity = IrisCameraEffects.fogDensity(isEyeInWater, waterVision);
        float playerMood = localCamera == null ? 0f : IrisCameraEffects.mood(localCamera.getCurrentMood());

        int eyeBlockLight = 0;
        int eyeSkyLight = 240;
        boolean moddedBiome = false;
        INPUT_PROVIDER.biome = -1;
        INPUT_PROVIDER.category = 0;
        INPUT_PROVIDER.precipitation = 0;
        if (level != null) {
            BlockPos bp = BlockPos.containing(camX, camY, camZ);
            var player = Minecraft.getInstance().player;
            BlockPos biomePos = player != null ? player.blockPosition() : bp;
            // ClientLevel.hasChunk always returns true, including while getBiome sees
            // the empty chunk. Seed smooth uniforms only once the real column arrives.
            if (awaitingInitialBiome && pack.expressionEvaluator() != null
                    && level.getChunkSource().hasChunk(biomePos.getX() >> 4, biomePos.getZ() >> 4)) {
                pack.expressionEvaluator().resetSmoothState();
                awaitingInitialBiome = false;
            }
            var holder = level.getBiome(biomePos);
            var key = holder.unwrapKey().orElse(null);
            moddedBiome = key != null && !"minecraft".equals(key.identifier().getNamespace());
            if (key != null && !moddedBiome) INPUT_PROVIDER.biome = IrisBiomeIds.id(key.identifier().getPath());
            INPUT_PROVIDER.category = irisBiomeCategory(holder);
            INPUT_PROVIDER.precipitation = switch (holder.value().getPrecipitationAt(biomePos, level.getSeaLevel())) {
                case NONE -> 0;
                case RAIN -> 1;
                case SNOW -> 2;
            };
            eyeBlockLight = level.getBrightness(LightLayer.BLOCK, bp) * 16;
            eyeSkyLight = level.getBrightness(LightLayer.SKY, bp) * 16;
        }
        int smoothedEyeBlock = BLOCK_LIGHT.sample(eyeBlockLight, frameTime);
        int smoothedEyeSky = SKY_LIGHT.sample(eyeSkyLight, frameTime);

        float blindness = 0.0f, nightVision = 0.0f, darkness = 0.0f;
        if (Minecraft.getInstance().player instanceof LivingEntity living) {
            blindness = living.getEffectBlendFactor(MobEffects.BLINDNESS, levelRenderState.worldPartialTicks);
            nightVision = living.getEffectBlendFactor(MobEffects.NIGHT_VISION, levelRenderState.worldPartialTicks);
            darkness = living.getEffectBlendFactor(MobEffects.DARKNESS, levelRenderState.worldPartialTicks);
        }
        float[] status = IrisCameraEffects.status(blindness, nightVision, darkness,
                Minecraft.getInstance().gameRenderer.gameRenderState().lightmapRenderState);

        boolean dayPaused = level != null && level.clockManager().getInstance(
                level.registryAccess().getOrThrow(net.minecraft.world.clock.WorldClocks.OVERWORLD)).isPaused();
        float frozenOffset = FROZEN_TIME.sample(nowNs, FrozenTimeOffset.shouldAccumulate(
                Minecraft.getInstance().getSingleplayerServer() != null, dayPaused));
        int utcMillis = (int) Math.floorMod(System.currentTimeMillis(), 86_400_000L);
        long rawDayTime = level != null ? level.getDefaultClockTime() : levelRenderState.gameTime;
        int worldTime = level != null && level.dimensionType().hasFixedTime() ? 0 : (int) (rawDayTime % 24000L);
        int worldDay = (int) (rawDayTime / 24000L);
        int moonPhase = (skyState != null && skyState.moonPhase != null) ? skyState.moonPhase.index() : 0;

        float clampedScale = Math.clamp(effScale, 0.5f, 1.0f);
        int scaledW = Math.max(16, Math.round(width * clampedScale));
        int scaledH = Math.max(16, Math.round(height * clampedScale));
        float screenBrightness = Minecraft.getInstance().options.gamma().get().floatValue();
        float aspect = (float) scaledW / (float) scaledH;
        float cloudH = levelRenderState.cloudHeight;
        var flash = level == null ? null : level.endFlashState();
        if (flash == null) {
            END_FLASH.reset();
        } else {
            END_FLASH.sample(GBUF_MV, flash.getXAngle(), flash.getYAngle(), flash.getIntensity(partial));
        }
        float endFlash = END_FLASH.current;

        int atlasW = 1024;
        int atlasH = 1024;
        try {
            var blockAtlasTex = Minecraft.getInstance().getTextureManager().getTexture(TextureAtlas.LOCATION_BLOCKS).textureView();
            if (blockAtlasTex != null) {
                atlasW = Math.max(1, blockAtlasTex.getWidth(0));
                atlasH = Math.max(1, blockAtlasTex.getHeight(0));
            }
        } catch (Throwable ignored) {}

        GBUF_MV.transformDirection(VEC_B.set(0.0f, 0.0f, -1.0f), VEC_A);
        float lookX = VEC_A.x, lookY = VEC_A.y, lookZ = VEC_A.z;

        // Sync world chunk sections for native shadow rasterizer & Iris block ID voxel grid for mc_Entity
        if (level != null) {
            engine.nativeRayTracingScene().syncWorldDataOnly((float) camX, (float) camY, (float) camZ);
            maybeUpdateBlockIdGrid(engine, pack, level, camIntX, camIntY, camIntZ);
        }

        GBUF_MV.get(M16_GBUF_MV);
        GBUF_MV_INV.get(M16_GBUF_MV_INV);
        GBUF_PROJ.get(M16_GBUF_PROJ);
        GBUF_PROJ_INV.get(M16_GBUF_PROJ_INV);
        GBUF_PREV_MV.get(M16_PREV_MV);
        GBUF_PREV_PROJ.get(M16_PREV_PROJ);
        SHAD_MV.get(M16_SHAD_MV);
        SHAD_MV_INV.get(M16_SHAD_MV_INV);
        SHAD_PROJ.get(M16_SHAD_PROJ);
        SHAD_PROJ_INV.get(M16_SHAD_PROJ_INV);
        SHAD_MVP.get(M16_SHAD_MVP);
        GBUF_MVP.get(M16_GBUF_MVP);

        INPUT_PROVIDER.viewW = scaledW;
        INPUT_PROVIDER.viewH = scaledH;
        INPUT_PROVIDER.aspectRatio = aspect;
        INPUT_PROVIDER.near = nearPlane;
        float shaderFar = IrisFrameGeometry.shaderFar(Minecraft.getInstance().options.getEffectiveRenderDistance());
        INPUT_PROVIDER.far = shaderFar;
        INPUT_PROVIDER.frameTime = frameTime;
        INPUT_PROVIDER.frameTimeCounter = frameTimeCounter;
        irisFrameCounter = FRAME_CLOCK.frame();
        INPUT_PROVIDER.frameCounter = irisFrameCounter;
        if (AUDIT && irisFrameCounter % 240 == 0) {
            LOGGER.info("IRIS frame={} time={} sunAngle={} sun={} rotation={} sky={} {} {} eye={} {} far={} grid={} brightness={} fog={} {} {} fogRange={} {} cloudHeight={}",
                    irisFrameCounter, worldTime, sunAngleNorm, sunWorld, pack.sunPathRotation(), skyR, skyG, skyB,
                    eyeBlockLight, eyeSkyLight, shaderFar, gridPopulated, screenBrightness, fogR, fogG, fogB, fogStart, fogEnd, cloudH);
        }
        INPUT_PROVIDER.worldTime = worldTime;
        INPUT_PROVIDER.worldDay = worldDay;
        INPUT_PROVIDER.moonPhase = moonPhase;
        INPUT_PROVIDER.sunAngle = sunAngleNorm;
        INPUT_PROVIDER.shadowAngle = shadowAngle;
        INPUT_PROVIDER.rainStrength = rainStrength;
        INPUT_PROVIDER.wetness = smoothedWetness;
        INPUT_PROVIDER.eyeBlockX = eyeBlockLight;
        INPUT_PROVIDER.eyeSkyY = eyeSkyLight;
        INPUT_PROVIDER.eyeSmoothX = smoothedEyeBlock;
        INPUT_PROVIDER.eyeSmoothY = smoothedEyeSky;
        INPUT_PROVIDER.isEyeInWater = isEyeInWater;
        INPUT_PROVIDER.moddedBiome = moddedBiome;
        int cameraFlags = 0;
        if (mc.options.mainHand().get() == net.minecraft.world.entity.HumanoidArm.LEFT) cameraFlags |= IrisUniformLayout.LEFT_HANDED;
        if (cameraEntity != null && cameraEntity.isInvisible()) cameraFlags |= IrisUniformLayout.INVISIBLE;
        if (cameraEntity instanceof LivingEntity living && living.isFallFlying()) cameraFlags |= IrisUniformLayout.GLIDING;
        if (cameraRenderState.fogData != null && cameraRenderState.fogData.shouldCreateBossFog) cameraFlags |= IrisUniformLayout.HEAVY_FOG;
        if (moddedBiome) cameraFlags |= IrisUniformLayout.MODDED_BIOME;
        if (mc.gui.hud.isHidden()) cameraFlags |= IrisUniformLayout.HIDDEN_HUD;
        if (cameraEntity != null && cameraEntity.isSpectator()) cameraFlags |= IrisUniformLayout.SPECTATOR;
        if (!mc.options.getCameraType().isFirstPerson()) cameraFlags |= IrisUniformLayout.DETACHED;
        INPUT_PROVIDER.alive = cameraEntity != null && cameraEntity.isAlive();
        INPUT_PROVIDER.onGround = cameraEntity != null && cameraEntity.onGround();
        INPUT_PROVIDER.sneaking = cameraEntity != null && cameraEntity.isShiftKeyDown();
        INPUT_PROVIDER.sprinting = cameraEntity != null && cameraEntity.isSprinting();
        INPUT_PROVIDER.eyeAltitude = (float) camY;
        INPUT_PROVIDER.blindness = blindness;
        INPUT_PROVIDER.nightVision = nightVision;
        INPUT_PROVIDER.darkness = darkness;
        INPUT_PROVIDER.darknessLight = status[3];
        INPUT_PROVIDER.screenBrightness = screenBrightness;
        INPUT_PROVIDER.mood = playerMood;
        INPUT_PROVIDER.endFlashIntensity = endFlash;
        INPUT_PROVIDER.sunPos[0] = vsSunX; INPUT_PROVIDER.sunPos[1] = vsSunY; INPUT_PROVIDER.sunPos[2] = vsSunZ;
        INPUT_PROVIDER.moonPos[0] = vsMoonX; INPUT_PROVIDER.moonPos[1] = vsMoonY; INPUT_PROVIDER.moonPos[2] = vsMoonZ;
        INPUT_PROVIDER.shadowLightPos[0] = vsLightX; INPUT_PROVIDER.shadowLightPos[1] = vsLightY; INPUT_PROVIDER.shadowLightPos[2] = vsLightZ;
        INPUT_PROVIDER.upPos[0] = vsUpX; INPUT_PROVIDER.upPos[1] = vsUpY; INPUT_PROVIDER.upPos[2] = vsUpZ;
        INPUT_PROVIDER.skyCol[0] = skyR; INPUT_PROVIDER.skyCol[1] = skyG; INPUT_PROVIDER.skyCol[2] = skyB;
        INPUT_PROVIDER.fogCol[0] = fogR; INPUT_PROVIDER.fogCol[1] = fogG; INPUT_PROVIDER.fogCol[2] = fogB;
        INPUT_PROVIDER.camPos[0] = (float) camX; INPUT_PROVIDER.camPos[1] = (float) camY; INPUT_PROVIDER.camPos[2] = (float) camZ;
        INPUT_PROVIDER.prevCamPos[0] = (float) prevCamX; INPUT_PROVIDER.prevCamPos[1] = (float) prevCamY; INPUT_PROVIDER.prevCamPos[2] = (float) prevCamZ;

        IrisExpressionEvaluator eval = pack.expressionEvaluator();
        if (eval != null && !eval.uniformSlots().isEmpty()) {
            eval.evaluateAll(INPUT_PROVIDER, CUSTOM_U_FLAT);
        }

        IrisUniformLayout.writeMat4(FRAME_UBO, OFF_GBUF_MV, M16_GBUF_MV);
        IrisUniformLayout.writeMat4(FRAME_UBO, OFF_GBUF_MV_INV, M16_GBUF_MV_INV);
        IrisUniformLayout.writeMat4(FRAME_UBO, OFF_GBUF_PROJ, M16_GBUF_PROJ);
        IrisUniformLayout.writeMat4(FRAME_UBO, OFF_GBUF_PROJ_INV, M16_GBUF_PROJ_INV);
        IrisUniformLayout.writeMat4(FRAME_UBO, OFF_GBUF_PREV_MV, M16_PREV_MV);
        IrisUniformLayout.writeMat4(FRAME_UBO, OFF_GBUF_PREV_PROJ, M16_PREV_PROJ);
        IrisUniformLayout.writeMat4(FRAME_UBO, OFF_SHAD_MV, M16_SHAD_MV);
        IrisUniformLayout.writeMat4(FRAME_UBO, OFF_SHAD_MV_INV, M16_SHAD_MV_INV);
        IrisUniformLayout.writeMat4(FRAME_UBO, OFF_SHAD_PROJ, M16_SHAD_PROJ);
        IrisUniformLayout.writeMat4(FRAME_UBO, OFF_SHAD_PROJ_INV, M16_SHAD_PROJ_INV);
        IrisUniformLayout.writeMat4(FRAME_UBO, OFF_GBUF_MVP, M16_GBUF_MVP);
        IrisUniformLayout.writeVec4(FRAME_UBO, OFF_END_FLASH, END_FLASH.direction.x,
                END_FLASH.direction.y, END_FLASH.direction.z, END_FLASH.previous);

        IrisUniformLayout.writeVec4(FRAME_UBO, OFF_CAMPOS_FTC, (float) camX, (float) camY, (float) camZ, frameTimeCounter);
        IrisUniformLayout.writeVec4(FRAME_UBO, OFF_PREVCAM_FT, (float) prevCamX, (float) prevCamY, (float) prevCamZ, frameTime);
        IrisUniformLayout.writeVec4(FRAME_UBO, OFF_SUNPOS_ANG, vsSunX, vsSunY, vsSunZ, sunAngleNorm);
        IrisUniformLayout.writeVec4(FRAME_UBO, OFF_MOONPOS_ANG, vsMoonX, vsMoonY, vsMoonZ, shadowAngle);
        IrisUniformLayout.writeVec4(FRAME_UBO, OFF_SHLIGHT_RAIN, vsLightX, vsLightY, vsLightZ, rainStrength);
        IrisUniformLayout.writeVec4(FRAME_UBO, OFF_UPPOS_WET, vsUpX, vsUpY, vsUpZ, smoothedWetness);
        IrisUniformLayout.writeVec4(FRAME_UBO, OFF_SKY_ASPECT, skyR, skyG, skyB, aspect);
        IrisUniformLayout.writeVec4(FRAME_UBO, OFF_FOG_START, fogR, fogG, fogB, fogStart);
        IrisUniformLayout.writeVec4(FRAME_UBO, OFF_FOG_PARAMS, fogEnd, fogDensity, nearPlane, shaderFar);
        IrisUniformLayout.writeVec4(FRAME_UBO, OFF_VIEW_PARAMS, scaledW, scaledH, screenBrightness, (float) camY);
        IrisUniformLayout.writeVec4(FRAME_UBO, OFF_STATUS_PARAMS, status[0], status[1], status[2], status[3]);
        IrisUniformLayout.writeVec4(FRAME_UBO, OFF_LOOK_MOOD, lookX, lookY, lookZ, playerMood);
        IrisUniformLayout.writeVec4(FRAME_UBO, OFF_EYEPOS_CLOUDH, (float) camX, (float) camY, (float) camZ, cloudH);
        IrisUniformLayout.writeVec4(FRAME_UBO, OFF_RELEYE_CENTERD, 0.0f, 0.0f, 0.0f, 0.5f);
        IrisUniformLayout.writeVec4(FRAME_UBO, OFF_CAMFRACT_RAINF, camFractX, camFractY, camFractZ, frozenOffset);
        IrisUniformLayout.writeVec4(FRAME_UBO, OFF_PREVCAMF_THUND, prevCamFractX, prevCamFractY, prevCamFractZ, thunderStrength);
        IrisUniformLayout.writeVec4(FRAME_UBO, OFF_LIGHTNING, 0.0f, 0.0f, 0.0f, 0.0f);
        IrisUniformLayout.writeVec4(FRAME_UBO, OFF_EXTRA_FLOAT0, endFlash, (float) pack.waterBlockId(), (float) atlasW, (float) atlasH);

        IrisUniformLayout.writeIvec4(FRAME_UBO, OFF_INT0, worldTime, worldDay, moonPhase, irisFrameCounter);
        IrisUniformLayout.writeIvec4(FRAME_UBO, OFF_INT1, isEyeInWater, eyeBlockLight, eyeSkyLight, smoothedEyeBlock);
        ItemStack main = mc.player == null ? ItemStack.EMPTY : mc.player.getMainHandItem();
        ItemStack off = mc.player == null ? ItemStack.EMPTY : mc.player.getOffhandItem();
        IrisUniformLayout.writeIvec4(FRAME_UBO, OFF_INT2, smoothedEyeSky,
                heldId(pack, main), emittedLight(main), heldId(pack, off));
        IrisUniformLayout.writeIvec4(FRAME_UBO, OFF_INT3, emittedLight(off), INPUT_PROVIDER.biome, dimensionId, pack.shadowResolution());
        // Low 16 bits remain camera flags. The legacy vertex adapter reads the high half.
        cameraFlags |= pack.aquaticPlantId() << 16;
        IrisUniformLayout.writeIvec4(FRAME_UBO, OFF_CAM_INT, camIntX, camIntY, camIntZ, cameraFlags);
        IrisUniformLayout.writeIvec4(FRAME_UBO, OFF_PREV_CAM_INT, prevCamIntX, prevCamIntY, prevCamIntZ, utcMillis);
        IrisUniformLayout.writeIvec4(FRAME_UBO, OFF_VOXEL_INFO, gridOriginX, gridOriginY, gridOriginZ, gridPopulated ? 1 : 0);
        MemorySegment.copy(CUSTOM_U_FLAT, 0, FRAME_UBO, ValueLayout.JAVA_FLOAT, OFF_CUSTOM_U, 256);
        if (DistantHorizonsSupport.active()) {
            writeDistantHorizonsPlanes();
        }

        GBUF_PREV_MV.set(GBUF_MV);
        GBUF_PREV_PROJ.set(GBUF_PROJ);
        hasPrevFrame = true;

        boolean started = pack.frameBegin(engine.nativeRayTracingScene().nativeHandle(), width, height, FRAME_UBO);
        if (started) {
            handPass = false;
            activeFramePack = pack;
            shadowCasterPack = pack;
            mainPassInterceptActive = true;
            opaqueCompleted = false;
        }
        return started;
    }

    public static void onOpaqueComplete() {
        if (mainPassInterceptActive && !opaqueCompleted && activeFramePack != null) {
            opaqueCompleted = true;
            activeFramePack.executeDeferred();
            // Iris beginTranslucents: deferred passes, then Distant Horizons water, then vanilla translucents.
            DhBridge.renderTranslucent(activeFramePack);
        }
    }

    public static boolean drawsDistantHorizons() {
        return mainPassInterceptActive && DhBridge.draws(activeFramePack);
    }

    /** Iris draws Distant Horizons' opaque terrain before vanilla's; here that is after the shadow pass. */
    public static void renderDistantHorizonsOpaque() {
        if (mainPassInterceptActive && activeFramePack != null) {
            DhBridge.renderOpaque(activeFramePack);
        }
    }

    // Distant Horizons planes, this frame and last (Iris DHCompat), and the projection built from them.
    private static final Matrix4f DH_PROJ = new Matrix4f();
    private static final Matrix4f DH_PROJ_INV = new Matrix4f();
    private static final float[] M16_DH_PROJ = new float[16];
    private static final float[] M16_DH_PROJ_INV = new float[16];
    private static float dhNear = 0.01f;
    private static float dhFar = 1.0f;
    private static float dhPrevNear = 0.01f;
    private static float dhPrevFar = 1.0f;
    private static boolean dhHasPrevious;

    private static void writeDistantHorizonsPlanes() {
        float tick = tickDelta();
        float near = DhBridge.nearPlane(tick);
        float far = Math.max(near + 1.0f, DhBridge.farPlane());
        if (!dhHasPrevious) {
            dhPrevNear = near;
            dhPrevFar = far;
            dhHasPrevious = true;
        }
        dhNear = near;
        dhFar = far;
        IrisUniformLayout.writeVec4(FRAME_UBO, IrisUniformLayout.OFF_DH_PLANES, near, far,
                (float) DhBridge.renderDistanceBlocks(), dhPrevNear);
        IrisUniformLayout.writeVec4(FRAME_UBO, IrisUniformLayout.OFF_DH_PREVIOUS_FAR, dhPrevFar, 0.0f, 0.0f, 0.0f);
        // Same GL form as gbufferProjection, with DH near and far (the shader-side dhProjection matches it).
        DH_PROJ.set(GBUF_PROJ)
                .m22(-(far + near) / (far - near))
                .m32(-(2.0f * far * near) / (far - near));
        DH_PROJ.get(M16_DH_PROJ);
        DH_PROJ_INV.set(DH_PROJ).invert().get(M16_DH_PROJ_INV);
        dhPrevNear = near;
        dhPrevFar = far;
    }

    public static Matrix4fc dhModelView() {
        return GBUF_MV;
    }

    /** The eye with view bobbing added, which {@link #dhModelView} turns around. */
    public static Vec3 eyePosition() {
        return new Vec3(camX, camY, camZ);
    }

    public static Matrix4fc dhProjection() {
        return DH_PROJ;
    }

    public static boolean farTerrainMoves() {
        return activeFramePack != null && activeFramePack.movesDhTerrain();
    }

    public static float tickDelta() {
        return Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(false);
    }

    /**
     * One Distant Horizons buffer with dh_terrain (slot 22) or dh_water (slot 23), into the gbuffers and DH depth.
     * The vertex shader decodes DH's 24-byte vertex (format 15) and adds the LOD's offset from the camera.
     * Culling, depth test and blending follow Iris's DH pipeline. Ranges are pairs of first quad and quad count.
     */
    public static boolean drawDistantHorizons(int slot, long vertexBuffer, long indexBuffer, boolean indexU16,
                                              int[] ranges, int rangeCount, float offX, float offY, float offZ,
                                              long blockAtlas) {
        LegacyIrisRuntimePack pack = activeFramePack;
        if (!mainPassInterceptActive || pack == null || rangeCount <= 0) return false;
        boolean water = slot == LegacyIrisRuntimePack.SLOT_DH_WATER;
        DRAW_MVP.set(DH_PROJ).mul(GBUF_MV).get(M16_DRAW_MVP);
        IrisUniformLayout.writeMat4(DRAW_UBO, DRAW_OFF_MV, M16_GBUF_MV);
        IrisUniformLayout.writeMat4(DRAW_UBO, DRAW_OFF_PROJ, M16_DH_PROJ);
        IrisUniformLayout.writeMat4(DRAW_UBO, DRAW_OFF_MVP, M16_DRAW_MVP);
        IrisUniformLayout.writeMat4(DRAW_UBO, DRAW_OFF_MV_INV, M16_GBUF_MV_INV);
        IrisUniformLayout.writeMat4(DRAW_UBO, DRAW_OFF_PROJ_INV, M16_DH_PROJ_INV);
        IrisUniformLayout.writeMat4(DRAW_UBO, DRAW_OFF_TEXMAT0, M16_IDENTITY);
        IrisUniformLayout.writeMat4(DRAW_UBO, DRAW_OFF_TEXMAT1, M16_LIGHTMAP);
        IrisUniformLayout.writeVec4(DRAW_UBO, DRAW_OFF_ENTCOL, 0.0f, 0.0f, 0.0f, 0.0f);
        IrisUniformLayout.writeVec4(DRAW_UBO, DRAW_OFF_CHK_ALPHA, offX, offY, offZ, -1.0f);
        IrisUniformLayout.writeIvec4(DRAW_UBO, DRAW_OFF_META, water ? 17 : 8, 0, 0, DH_VERTEX_FORMAT);
        IrisUniformLayout.writeVec4(DRAW_UBO, DRAW_OFF_COLMOD, 1.0f, 1.0f, 1.0f, 1.0f);
        if (!pack.gbufferBeginDraw(slot, MetalityFFM.DEPTH_GREATER, true,
                water ? MetalityFFM.CULL_NONE : MetalityFFM.CULL_BACK, false,
                water ? MetalityFFM.BLEND_ALPHA : MetalityFFM.BLEND_OPAQUE, DRAW_UBO,
                vertexBuffer, 0L, 0L, 0L, blockAtlas, 0L, 0L, 0L, 0L)) {
            return false;
        }
        int quadIndexBytes = 6 * (indexU16 ? Short.BYTES : Integer.BYTES);
        for (int i = 0; i < rangeCount; ++i) {
            pack.drawIndexed(indexBuffer, (long) ranges[i * 2] * quadIndexBytes, ranges[i * 2 + 1] * 6, indexU16);
        }
        return true;
    }

    /** Format 15, six words a vertex: DH's POS_META_COLOR_MATERIAL_NORMAL_TEXTURE_OFFSET. */
    public static final int DH_VERTEX_FORMAT = 15 | (6 << 8);

    private static int irisBiomeCategory(net.minecraft.core.Holder<net.minecraft.world.level.biome.Biome> biome) {
        if (biome.is(BiomeTags.WITHOUT_WANDERING_TRADER_SPAWNS)) return 0;
        if (biome.is(BiomeTags.HAS_VILLAGE_SNOWY)) return 7;
        if (biome.is(BiomeTags.IS_HILL)) return 2;
        if (biome.is(BiomeTags.IS_TAIGA)) return 1;
        if (biome.is(BiomeTags.IS_OCEAN)) return 11;
        if (biome.is(BiomeTags.IS_JUNGLE)) return 3;
        if (biome.is(BiomeTags.IS_FOREST)) return 10;
        if (biome.is(BiomeTags.IS_BADLANDS)) return 4;
        if (biome.is(BiomeTags.IS_NETHER)) return 16;
        if (biome.is(BiomeTags.IS_END)) return 8;
        if (biome.is(BiomeTags.IS_BEACH)) return 9;
        if (biome.is(BiomeTags.HAS_DESERT_PYRAMID)) return 12;
        if (biome.is(BiomeTags.IS_RIVER)) return 13;
        if (biome.is(BiomeTags.ALLOWS_SURFACE_SLIME_SPAWNS)) return 14;
        if (biome.is(BiomeTags.WITHOUT_ZOMBIE_SIEGES)) return 15;
        if (biome.is(BiomeTags.IS_MOUNTAIN)) return 17;
        return 5;
    }

    /** The game writes depth bias for reversed depth, where larger is nearer. Pack draws use standard depth, where smaller is nearer. */
    public static float standardDepthBias(float reversedDepthBias) {
        return 0.0f - reversedDepthBias; // not a plain minus, which would turn 0 into -0
    }

    private static int heldId(LegacyIrisRuntimePack pack, ItemStack stack) {
        return pack.config().itemIdMap().getOrDefault(BuiltInRegistries.ITEM.getKey(stack.getItem()).toString(), -1);
    }

    /** Arms, maps and shields have their own textures, so only draws from an item or block atlas count. */
    private static int heldItemId(LegacyIrisRuntimePack pack, MetalPearlTextureView texture) {
        var player = Minecraft.getInstance().player;
        if (player == null || texture == null) return 0;
        var textures = Minecraft.getInstance().getTextureManager();
        if (texture != textures.getTexture(TextureAtlas.LOCATION_ITEMS).textureView()
                && texture != textures.getTexture(TextureAtlas.LOCATION_BLOCKS).textureView()) return 0;
        return IrisHeldItem.forHandDraw(player.getMainHandItem().getItem(), player.getOffhandItem().getItem(),
                pack.config().itemIdMap(), pack.config().blockIdMap());
    }

    private static int emittedLight(ItemStack stack) {
        return stack.getItem() instanceof BlockItem block ? block.getBlock().defaultBlockState().getLightEmission() : 0;
    }

    private static boolean handPass;
    private static final Matrix4f HAND_PROJ = new Matrix4f();
    private static final float[] M16_HAND_PROJ = new float[16];
    private static final float[] M16_HAND_PROJ_INV = new float[16];

    public static void beginHand(CameraRenderState camera, int width, int height) {
        if (!isMainPassInterceptActive()) return;
        handPass = true;
        // Iris compresses NDC depth about the midpoint, preserving the HUD FOV.
        HAND_PROJ.identity().scale(1f, 1f, 0.125f).perspective(
                (float) Math.toRadians(camera.hudFov), (float) width / Math.max(1, height),
                0.05f, camera.depthFar);
        HAND_PROJ.get(M16_HAND_PROJ);
        DRAW_MV_INV.set(HAND_PROJ).invert().get(M16_HAND_PROJ_INV);
    }

    public static boolean onLevelRenderEnd(
            MetalGpuTexture mainColor,
            MetalGpuTexture mainDepth
    ) {
        LegacyIrisRuntimePack pack = activeFramePack;
        handPass = false;
        boolean wasActive = mainPassInterceptActive;
        mainPassInterceptActive = false;
        activeFramePack = null;
        if (!wasActive || pack == null) {
            return false;
        }
        if (!opaqueCompleted) {
            opaqueCompleted = true;
            pack.executeDeferred();
        }
        return pack.executeCompositeAndFinal(
                mainColor.handle(),
                mainDepth != null ? mainDepth.handle() : 0L
        );
    }

    public static boolean prepareAndBeginIrisDraw(
            MetalRenderPipeline pipeline,
            MetalPearlBuffer vb0, long vb0Off,
            MetalPearlBuffer vb1, long vb1Off,
            MetalPearlTextureView tex0, MetalPearlSampler samp0,
            MetalPearlTextureView tex1, MetalPearlSampler samp1,
            MetalPearlTextureView tex2, MetalPearlSampler samp2,
            MetalPearlBuffer dynamicTransformsBuf, long dynamicTransformsOff,
            MetalPearlBuffer terrainUniformBuf, long terrainUniformOff,
            MetalPearlBuffer chunkSectionBuf, long chunkSectionOff,
            boolean isIndexed,
            int instanceCount
    ) {
        LegacyIrisRuntimePack pack = activeFramePack;
        if (!mainPassInterceptActive || pack == null || pipeline == null) {
            return false;
        }

        String pName = pipeline.name() != null ? pipeline.name().toLowerCase(Locale.ROOT) : "";
        // Trimmed armour and patterned shields add the shimmer in a separate draw. Everything else paints it with the item.
        boolean glintOnly = isGlintOnly(pName);
        int glintFlags = glintFlags(pName);
        int slot = handPass && !glintOnly ? LegacyIrisRuntimePack.SLOT_HAND : mapPipelineToGbufferSlot(pName);

        boolean isSolidTerrain = (slot == LegacyIrisRuntimePack.SLOT_TERRAIN_SOLID);
        boolean isTranslucent = (slot == LegacyIrisRuntimePack.SLOT_WATER)
                || (slot == LegacyIrisRuntimePack.SLOT_WEATHER)
                || (slot == LegacyIrisRuntimePack.SLOT_CLOUDS)
                || (slot == LegacyIrisRuntimePack.SLOT_ENTITIES_TRANS)
                || (slot == LegacyIrisRuntimePack.SLOT_BLOCK_TRANS)
                || pName.contains("translucent") || pName.contains("water") || pName.contains("tripwire");
        boolean isText = pName.contains("text") && !pName.contains("text_background");
        boolean isEntityLike = handPass || (slot == LegacyIrisRuntimePack.SLOT_ENTITIES)
                || (slot == LegacyIrisRuntimePack.SLOT_ENTITIES_TRANS)
                || (slot == LegacyIrisRuntimePack.SLOT_ENTITIES_GLOW);
        boolean solidHsr = isSolidTerrain
                || (!isTranslucent && !isText && !isEntityLike && usesOpaqueProgram(pName));
        int drawBlendMode;
        if (isSolidTerrain) {
            drawBlendMode = MetalityFFM.BLEND_OPAQUE;
        } else if (pipeline.blendMode0() != MetalityFFM.BLEND_OPAQUE) {
            drawBlendMode = pipeline.blendMode0();
        } else if (isTranslucent) {
            drawBlendMode = MetalityFFM.BLEND_ALPHA;
        } else {
            drawBlendMode = MetalityFFM.BLEND_OPAQUE;
        }

        boolean skyTriangle = pName.endsWith("/blit_sky");
        int packedVtx = skyTriangle ? 14 : mapVertexFormatMeta(pipeline, vb1 != null);

        // Extract DynamicTransforms / TerrainUniform / ChunkSection from MC UBOs
        float modR = 1.0f, modG = 1.0f, modB = 1.0f, modA = 1.0f;
        float chunkOffX = 0.0f, chunkOffY = 0.0f, chunkOffZ = 0.0f;
        boolean hasTexMat = false;
        boolean hasDynMv = false;

        if (dynamicTransformsBuf != null && !dynamicTransformsBuf.isClosed()
                && dynamicTransformsOff + 156L <= dynamicTransformsBuf.nativeBuffer().sizeBytes()) {
            MemorySegment seg = dynamicTransformsBuf.nativeBuffer().cpuSegment();
            MemorySegment.copy(seg, ValueLayout.JAVA_FLOAT.withOrder(ByteOrder.LITTLE_ENDIAN), dynamicTransformsOff, M16_DRAW_MV, 0, 16);
            MemorySegment.copy(seg, ValueLayout.JAVA_FLOAT.withOrder(ByteOrder.LITTLE_ENDIAN), dynamicTransformsOff + 64L, M16_TEX0, 0, 16);
            modR = seg.get(ValueLayout.JAVA_FLOAT, dynamicTransformsOff + 128L);
            modG = seg.get(ValueLayout.JAVA_FLOAT, dynamicTransformsOff + 132L);
            modB = seg.get(ValueLayout.JAVA_FLOAT, dynamicTransformsOff + 136L);
            modA = seg.get(ValueLayout.JAVA_FLOAT, dynamicTransformsOff + 140L);
            chunkOffX = seg.get(ValueLayout.JAVA_FLOAT, dynamicTransformsOff + 144L);
            chunkOffY = seg.get(ValueLayout.JAVA_FLOAT, dynamicTransformsOff + 148L);
            chunkOffZ = seg.get(ValueLayout.JAVA_FLOAT, dynamicTransformsOff + 152L);
            hasDynMv = true;
            hasTexMat = true;
        } else if (terrainUniformBuf != null && !terrainUniformBuf.isClosed()
                && terrainUniformOff + 64L <= terrainUniformBuf.nativeBuffer().sizeBytes()) {
            MemorySegment seg = terrainUniformBuf.nativeBuffer().cpuSegment();
            MemorySegment.copy(seg, ValueLayout.JAVA_FLOAT.withOrder(ByteOrder.LITTLE_ENDIAN), terrainUniformOff, M16_DRAW_MV, 0, 16);
            hasDynMv = true;
        }

        if (glintOnly) {
            modA *= glintStrength();
        }
        if (glintFlags != 0) {
            M16_TEX0[IrisUniformLayout.GLINT_STRENGTH_ELEMENT] = glintStrength();
        }

        boolean chunkSection = chunkSectionBuf != null && !chunkSectionBuf.isClosed()
                && chunkSectionOff + 12L <= chunkSectionBuf.nativeBuffer().sizeBytes();
        if (!hasDynMv) {
            DRAW_MV.set(GBUF_MV);
        } else if (handPass) {
            DRAW_MV.set(M16_DRAW_MV); // the game shakes the hand's own pose
        } else {
            // Chunk sections are placed from the shaken eye: below, or for packed terrain in the vertex shader.
            boolean fromEye = chunkSection || pipeline.packedTerrain();
            IrisFrameGeometry.shaken(BOB_MAT, GAME_MV.set(M16_DRAW_MV), fromEye, DRAW_MV);
        }
        DRAW_MV.get(M16_DRAW_MV);
        DRAW_MV_INV.set(DRAW_MV).invert().get(M16_DRAW_MV_INV);
        DRAW_MVP.set(handPass ? HAND_PROJ : GBUF_PROJ).mul(DRAW_MV).get(M16_DRAW_MVP);

        if (chunkSection) {
            MemorySegment seg = chunkSectionBuf.nativeBuffer().cpuSegment();
            int cx = seg.get(ValueLayout.JAVA_INT, chunkSectionOff);
            int cy = seg.get(ValueLayout.JAVA_INT, chunkSectionOff + 4L);
            int cz = seg.get(ValueLayout.JAVA_INT, chunkSectionOff + 8L);
            chunkOffX += (cx - camIntX) - camFractX;
            chunkOffY += (cy - camIntY) - camFractY;
            chunkOffZ += (cz - camIntZ) - camFractZ;
        }

        float alphaTestRef = resolveDrawAlphaRef(pack.config(), pName, isSolidTerrain,
                IrisAlphaTest.isSectionCutout(pName, pipeline.packedTerrain()));
        int renderStage = mapPipelineToRenderStage(pName, slot);

        IrisUniformLayout.writeMat4(DRAW_UBO, DRAW_OFF_MV, M16_DRAW_MV);
        IrisUniformLayout.writeMat4(DRAW_UBO, DRAW_OFF_PROJ, handPass ? M16_HAND_PROJ : M16_GBUF_PROJ);
        IrisUniformLayout.writeMat4(DRAW_UBO, DRAW_OFF_MVP, M16_DRAW_MVP);
        IrisUniformLayout.writeMat4(DRAW_UBO, DRAW_OFF_MV_INV, M16_DRAW_MV_INV);
        IrisUniformLayout.writeMat4(DRAW_UBO, DRAW_OFF_PROJ_INV, handPass ? M16_HAND_PROJ_INV : M16_GBUF_PROJ_INV);
        IrisUniformLayout.writeMat4(DRAW_UBO, DRAW_OFF_TEXMAT0, hasTexMat ? M16_TEX0 : M16_IDENTITY);
        IrisUniformLayout.writeMat4(DRAW_UBO, DRAW_OFF_TEXMAT1, M16_LIGHTMAP);
        IrisUniformLayout.writeVec4(DRAW_UBO, DRAW_OFF_ENTCOL, 0.0f, 0.0f, 0.0f, 0.0f);
        IrisUniformLayout.writeVec4(DRAW_UBO, DRAW_OFF_CHK_ALPHA, chunkOffX, chunkOffY, chunkOffZ, alphaTestRef);
        int entityId = !handPass && (isEntityLike || slot == LegacyIrisRuntimePack.SLOT_SPIDEREYES)
                ? IrisEntityIds.forDraw(tex0) : 0;
        IrisUniformLayout.writeIvec4(DRAW_UBO, DRAW_OFF_META, renderStage, entityId, handPass ? heldItemId(pack, tex0) : 0, packedVtx | glintFlags);
        IrisUniformLayout.writeVec4(DRAW_UBO, DRAW_OFF_COLMOD, modR, modG, modB, modA);

        long vb0Handle = vb0 != null ? vb0.nativeBuffer().handle() : 0L;
        long vb1Handle = vb1 != null ? vb1.nativeBuffer().handle() : 0L;
        long t0Handle = tex0 != null ? tex0.resolvedNativeTexture().handle() : 0L;
        long s0Handle = atlasSampler(pipeline, samp0);
        long t1Handle = tex1 != null ? tex1.resolvedNativeTexture().handle() : 0L;
        long t2Handle = tex2 != null ? tex2.resolvedNativeTexture().handle() : 0L;
        long s2Handle = samp2 != null ? samp2.nativeHandle() : 0L;

        if (AUDIT && irisFrameCounter == 960 && pipeline.packedTerrain() && samp0 != null) {
            LOGGER.info("IRIS atlas {} min={} mag={} anisotropy={} lod={}", pName, samp0.getMinFilter(),
                    samp0.getMagFilter(), samp0.getMaxAnisotropy(), samp0.getMaxLod());
        }
        if ((AUDIT && irisFrameCounter == 960) || (isEntityLike && !loggedFirstEntityDraw)) {
            loggedFirstEntityDraw = true;
            LOGGER.info(
                    "[Metality-Iris] Draw: pipeline={}, slot={}, packedVtx=0x{}, tex0={}, tex1={}, tex2={}, solidHsr={}, blend={}, alphaRef={}",
                    pName, slot, Integer.toHexString(packedVtx), t0Handle, t1Handle, t2Handle, solidHsr, drawBlendMode, alphaTestRef
            );
        }

        return pack.gbufferBeginDraw(
                slot,
                skyTriangle ? MetalityFFM.DEPTH_EQUAL : pipeline.depthCompare(),
                !skyTriangle && pipeline.depthWriteEnabled(),
                skyTriangle ? MetalityFFM.CULL_NONE : pipeline.cullMode(),
                solidHsr,
                drawBlendMode,
                DRAW_UBO,
                vb0Handle, vb0Off,
                vb1Handle, vb1Off,
                t0Handle, s0Handle,
                t2Handle, s2Handle,
                t1Handle
        );
    }

    /** The pack's entity numbers, empty while no pack is drawing. */
    static Map<String, Integer> entityNumbers() {
        LegacyIrisRuntimePack pack = shadowCasterPack;
        return pack == null || !legacyIrisPackLoaded ? Map.of() : pack.config().entityIdMap();
    }

    /** The loaded pack draws a sun or moon shadow map in this dimension. */
    public static boolean hasShadowMap(ClientLevel level) {
        LegacyIrisRuntimePack pack = shadowCasterPack;
        return legacyIrisPackLoaded && pack != null && pack.isReady() && pack.hasShadowShader()
                && !dimensionIsNonOverworld(level);
    }

    public static boolean castsShadow(boolean localPlayer, boolean spectator,
                                      double dx, double dy, double dz, float size) {
        LegacyIrisRuntimePack pack = shadowCasterPack;
        return pack != null && IrisShadowCasters.casts(pack.config().shadowEntities(), pack.config().shadowPlayer(),
                localPlayer, spectator, dx, dy, dz, size, IrisShadowCasters.range(pack.config(), pack.shadowDistance()));
    }

    public static boolean prepareAndBeginIrisShadowDraw(
            MetalRenderPipeline pipeline,
            MetalPearlBuffer vb0, long vb0Off,
            MetalPearlBuffer vb1, long vb1Off,
            MetalPearlTextureView tex0, MetalPearlSampler samp0,
            MetalPearlTextureView tex2, MetalPearlSampler samp2,
            MetalPearlBuffer dynamicTransforms, long dynamicOffset,
            MetalPearlBuffer chunkSectionBuf, long chunkSectionOff
    ) {
        LegacyIrisRuntimePack pack = activeFramePack;
        if (!shadowPassActive || !mainPassInterceptActive || pack == null || pipeline == null) {
            return false;
        }
        String pName = pipeline.name() != null ? pipeline.name().toLowerCase(Locale.ROOT) : "";
        boolean isSolidTerrain = pipeline.packedTerrain() && pName.contains("solid") && !pName.contains("cutout") && !pName.contains("translucent");
        int packedVtx = mapVertexFormatMeta(pipeline, vb1 != null);

        float chunkOffX = 0.0f, chunkOffY = 0.0f, chunkOffZ = 0.0f;
        if (chunkSectionBuf != null && !chunkSectionBuf.isClosed()
                && chunkSectionOff + 12L <= chunkSectionBuf.nativeBuffer().sizeBytes()) {
            MemorySegment seg = chunkSectionBuf.nativeBuffer().cpuSegment();
            int cx = seg.get(ValueLayout.JAVA_INT, chunkSectionOff);
            int cy = seg.get(ValueLayout.JAVA_INT, chunkSectionOff + 4L);
            int cz = seg.get(ValueLayout.JAVA_INT, chunkSectionOff + 8L);
            chunkOffX = (cx - camIntX) - camFractX;
            chunkOffY = (cy - camIntY) - camFractY;
            chunkOffZ = (cz - camIntZ) - camFractZ;
        }

        System.arraycopy(M16_SHAD_MV, 0, M16_SHADOW_DRAW_MV, 0, 16);
        System.arraycopy(M16_SHAD_MV_INV, 0, M16_SHADOW_DRAW_MV_INV, 0, 16);
        System.arraycopy(M16_SHAD_MVP, 0, M16_SHADOW_DRAW_MVP, 0, 16);
        if (!pipeline.packedTerrain() && !pipeline.isEntityShadowCaster()) return false;
        boolean entity = !pipeline.packedTerrain();
        if (entity && dynamicTransforms != null && !dynamicTransforms.isClosed()
                && dynamicOffset + 64L <= dynamicTransforms.nativeBuffer().sizeBytes()) {
            MemorySegment.copy(dynamicTransforms.nativeBuffer().cpuSegment(), ValueLayout.JAVA_FLOAT,
                    dynamicOffset, M16_DRAW_MV, 0, 16);
            IrisFrameGeometry.shaken(BOB_MAT, GAME_MV.set(M16_DRAW_MV), false, DRAW_MV);
            SHADOW_DRAW_MV.set(SHAD_MV).mul(GBUF_MV_INV).mul(DRAW_MV).get(M16_SHADOW_DRAW_MV);
            SHADOW_DRAW_MV_INV.set(SHADOW_DRAW_MV).invert().get(M16_SHADOW_DRAW_MV_INV);
            SHADOW_DRAW_MVP.set(SHAD_PROJ).mul(SHADOW_DRAW_MV).get(M16_SHADOW_DRAW_MVP);
            if (AUDIT && irisFrameCounter == 960) LOGGER.info("IRIS shadow caster={}", pName);
        }

        float alphaTestRef = isSolidTerrain ? -1.0f : IrisAlphaTest.cutout(
                pack.config().alphaTestThresholds(), pack.config().worldPrefix(),
                IrisAlphaTest.isSectionCutout(pName, pipeline.packedTerrain()), true);
        int cullMode = (isSolidTerrain && pack.config().shadowCullingReversed())
                ? MetalityFFM.CULL_FRONT
                : MetalityFFM.CULL_NONE;

        IrisUniformLayout.writeMat4(DRAW_UBO, DRAW_OFF_MV, M16_SHADOW_DRAW_MV);
        IrisUniformLayout.writeMat4(DRAW_UBO, DRAW_OFF_PROJ, M16_SHAD_PROJ);
        IrisUniformLayout.writeMat4(DRAW_UBO, DRAW_OFF_MVP, M16_SHADOW_DRAW_MVP);
        IrisUniformLayout.writeMat4(DRAW_UBO, DRAW_OFF_MV_INV, M16_SHADOW_DRAW_MV_INV);
        IrisUniformLayout.writeMat4(DRAW_UBO, DRAW_OFF_PROJ_INV, M16_SHAD_PROJ_INV);
        IrisUniformLayout.writeMat4(DRAW_UBO, DRAW_OFF_TEXMAT0, M16_IDENTITY);
        IrisUniformLayout.writeMat4(DRAW_UBO, DRAW_OFF_TEXMAT1, M16_LIGHTMAP);
        IrisUniformLayout.writeVec4(DRAW_UBO, DRAW_OFF_ENTCOL, 0.0f, 0.0f, 0.0f, 0.0f);
        IrisUniformLayout.writeVec4(DRAW_UBO, DRAW_OFF_CHK_ALPHA, chunkOffX, chunkOffY, chunkOffZ, alphaTestRef);
        IrisUniformLayout.writeIvec4(DRAW_UBO, DRAW_OFF_META, entity ? 11 : isSolidTerrain ? 8 : 10,
                entity ? 1 : 0, 0, packedVtx);
        IrisUniformLayout.writeVec4(DRAW_UBO, DRAW_OFF_COLMOD, 1.0f, 1.0f, 1.0f, 1.0f);

        long vb0Handle = vb0 != null ? vb0.nativeBuffer().handle() : 0L;
        long vb1Handle = vb1 != null ? vb1.nativeBuffer().handle() : 0L;
        long t0Handle = tex0 != null ? tex0.resolvedNativeTexture().handle() : 0L;
        long s0Handle = atlasSampler(pipeline, samp0);
        long t2Handle = tex2 != null ? tex2.resolvedNativeTexture().handle() : 0L;
        long s2Handle = samp2 != null ? samp2.nativeHandle() : 0L;

        return pack.shadowBeginDraw(
                isSolidTerrain,
                cullMode,
                DRAW_UBO,
                vb0Handle, vb0Off,
                vb1Handle, vb1Off,
                t0Handle, s0Handle,
                t2Handle, s2Handle
        );
    }

    private static long atlasSampler(MetalRenderPipeline pipeline, MetalPearlSampler sampler) {
        // Vanilla 26.4 binds linear filtering even for NONE and snaps texels in terrain.fsh.
        // Legacy packs sample the atlas directly. Request the native nearest sampler instead.
        if (pipeline.packedTerrain() && Minecraft.getInstance().options.textureFiltering().get()
                == net.minecraft.client.TextureFilteringMethod.NONE) return 0L;
        return sampler == null ? 0L : sampler.nativeHandle();
    }

    private static int mapPipelineToRenderStage(String pName, int slot) {
        if (pName.contains("sunrise") || pName.contains("sunset")) return 2;
        if (pName.contains("stars")) return 6;
        if (pName.contains("sun")) return 4;
        if (pName.contains("moon")) return 5;
        if (pName.contains("celestial")) {
            float dotSun = M16_DRAW_MV[12] * lastVsSunX + M16_DRAW_MV[13] * lastVsSunY + M16_DRAW_MV[14] * lastVsSunZ;
            if (Math.abs(dotSun) > 1.0f) {
                return dotSun >= 0.0f ? 4 : 5;
            }
            float col0LenSq = M16_DRAW_MV[0] * M16_DRAW_MV[0]
                    + M16_DRAW_MV[1] * M16_DRAW_MV[1]
                    + M16_DRAW_MV[2] * M16_DRAW_MV[2];
            return col0LenSq >= 625.0f ? 4 : 5;
        }
        return switch (slot) {
            case LegacyIrisRuntimePack.SLOT_SKYBASIC -> 1;
            case LegacyIrisRuntimePack.SLOT_SKYTEXTURED -> 4;
            case LegacyIrisRuntimePack.SLOT_TERRAIN_SOLID -> 8;
            case LegacyIrisRuntimePack.SLOT_TERRAIN_CUTOUT, LegacyIrisRuntimePack.SLOT_TERRAIN -> 10;
            case LegacyIrisRuntimePack.SLOT_ENTITIES, LegacyIrisRuntimePack.SLOT_ENTITIES_GLOW -> 11;
            case LegacyIrisRuntimePack.SLOT_BLOCK, LegacyIrisRuntimePack.SLOT_BLOCK_TRANS -> 12;
            case LegacyIrisRuntimePack.SLOT_DAMAGEDBLOCK -> 13;
            case LegacyIrisRuntimePack.SLOT_LINE -> 14;
            case LegacyIrisRuntimePack.SLOT_HAND -> 16;
            case LegacyIrisRuntimePack.SLOT_WATER -> 17;
            case LegacyIrisRuntimePack.SLOT_TEXTURED, LegacyIrisRuntimePack.SLOT_TEXTURED_LIT -> 19;
            case LegacyIrisRuntimePack.SLOT_CLOUDS -> 20;
            case LegacyIrisRuntimePack.SLOT_WEATHER -> 21;
            default -> 0;
        };
    }

    /** False when the program must keep its alpha test, because the opaque variant drops every discard. */
    static boolean usesOpaqueProgram(String pName) {
        return !pName.contains("cutout") && !pName.contains("particle")
                && !pName.contains("armor") && !pName.contains("item") && !pName.contains("crumbling");
    }

    private static boolean isGlintOnly(String pName) {
        return pName.endsWith("/glint");
    }

    /** Draw flags for a pipeline that paints an item and its shimmer together. */
    public static int glintFlags(String pName) {
        if (!pName.contains("glint") || isGlintOnly(pName)) return 0;
        return IrisUniformLayout.DRAW_GLINT | (pName.endsWith("glint_special") ? IrisUniformLayout.DRAW_GLINT_SPECIAL : 0);
    }

    private static float glintStrength() {
        return Minecraft.getInstance().options.glintStrength().get().floatValue();
    }

    public static int mapPipelineToGbufferSlot(String pName) {
        if (pName == null) return LegacyIrisRuntimePack.SLOT_TEXTURED_LIT;
        if (pName.contains("solid_terrain") || pName.contains("terrain_solid") || pName.endsWith("/solid")) {
            return LegacyIrisRuntimePack.SLOT_TERRAIN_SOLID;
        }
        if (isGlintOnly(pName)) {
            return LegacyIrisRuntimePack.SLOT_ARMOR_GLINT;
        }
        if (pName.contains("beacon")) {
            return LegacyIrisRuntimePack.SLOT_BEACONBEAM;
        }
        if (pName.contains("eyes")) {
            return LegacyIrisRuntimePack.SLOT_SPIDEREYES;
        }
        if (pName.contains("entity") || pName.contains("armor") || pName.contains("item")) {
            if (pName.contains("translucent")) {
                return LegacyIrisRuntimePack.SLOT_ENTITIES_TRANS;
            }
            if (pName.contains("glow") || pName.contains("outline")) {
                return LegacyIrisRuntimePack.SLOT_ENTITIES_GLOW;
            }
            return LegacyIrisRuntimePack.SLOT_ENTITIES;
        }
        if (pName.contains("crumbling")) {
            return LegacyIrisRuntimePack.SLOT_DAMAGEDBLOCK;
        }
        if (pName.contains("block")) {
            return pName.contains("translucent")
                    ? LegacyIrisRuntimePack.SLOT_BLOCK_TRANS
                    : LegacyIrisRuntimePack.SLOT_BLOCK;
        }
        if (pName.contains("cutout")) {
            return LegacyIrisRuntimePack.SLOT_TERRAIN_CUTOUT;
        }
        if (pName.contains("translucent_terrain") || pName.contains("terrain_translucent") || pName.contains("water") || pName.contains("tripwire")) {
            return LegacyIrisRuntimePack.SLOT_WATER;
        }
        if (pName.contains("terrain")) {
            return LegacyIrisRuntimePack.SLOT_TERRAIN;
        }
        if (pName.contains("sun") || pName.contains("moon") || pName.contains("end_sky")
                || pName.contains("skytextured") || pName.contains("celestial")) {
            return LegacyIrisRuntimePack.SLOT_SKYTEXTURED;
        }
        if (pName.contains("sky") || pName.contains("stars") || pName.contains("sunrise")) {
            return LegacyIrisRuntimePack.SLOT_SKYBASIC;
        }
        if (pName.contains("cloud")) {
            return LegacyIrisRuntimePack.SLOT_CLOUDS;
        }
        // Particle Rain names its blended particle pipeline particles_particlerain_blended.
        // Iris treats it as particles even though the mod name contains "rain".
        if (pName.contains("particles_particlerain_")) {
            return LegacyIrisRuntimePack.SLOT_TEXTURED_LIT;
        }
        if (pName.contains("weather") || pName.contains("rain") || pName.contains("snow")) {
            return LegacyIrisRuntimePack.SLOT_WEATHER;
        }
        if (pName.contains("lines") || pName.endsWith("/line") || pName.endsWith("_line")) {
            return LegacyIrisRuntimePack.SLOT_LINE;
        }
        if (pName.contains("particle")) {
            return LegacyIrisRuntimePack.SLOT_TEXTURED_LIT;
        }
        if (pName.contains("text_background") || pName.contains("leash")) {
            return LegacyIrisRuntimePack.SLOT_BASIC;
        }
        if (pName.contains("text")) {
            return LegacyIrisRuntimePack.SLOT_TEXTURED_LIT;
        }
        if (pName.contains("hand")) {
            return LegacyIrisRuntimePack.SLOT_HAND;
        }
        return LegacyIrisRuntimePack.SLOT_TEXTURED_LIT;
    }

    public static int mapVertexFormatMeta(MetalRenderPipeline pipeline, boolean hasVb1) {
        if (pipeline.packedTerrain()) {
            int sectionWords = pipeline.usesChunkSection() ? 0 : pipeline.vbLayouts()[0].stride() / 4;
            return 13 | (sectionWords << 8);
        }
        return mapVertexFormatMeta(
                pipeline.name(),
                pipeline.vbLayouts(),
                pipeline.attributes(),
                hasVb1
        );
    }

    public static int mapVertexFormatMeta(
            String pipelineName,
            MetalityFFM.VertexBufferLayoutDesc[] vbs,
            MetalityFFM.VertexAttributeDesc[] attrs,
            boolean hasVb1
    ) {
        int stride0 = (vbs != null && vbs.length > 0) ? vbs[0].stride() : 28;
        int strideWords = Math.max(3, stride0 / 4);
        boolean isMultidraw = hasVb1 && vbs != null && vbs.length > 1;
        int attrCount = attrs != null ? attrs.length : 0;

        int fmt;
        if ((stride0 == 36 || stride0 == 44) && attrCount >= 6) {
            fmt = 2; // ENTITY (36B) / ENTITY_GLINT_SPECIAL (44B)
        } else if (stride0 == 28 && attrCount >= 4) {
            String pName = pipelineName != null ? pipelineName.toLowerCase(Locale.ROOT) : "";
            if (attrs[1].format() == MetalityFFM.VTX_FLOAT2) {
                if (attrs[2].format() == MetalityFFM.VTX_SHORT2) {
                    fmt = 9; // POSITION_TEX_LIGHTMAP_COLOR (world text)
                } else if (attrs[3].format() == MetalityFFM.VTX_BYTE4_NORM) {
                    fmt = 10; // POSITION_TEX_COLOR_NORMAL
                } else {
                    fmt = 3; // PARTICLE
                }
            } else if (pName.contains("particle")) {
                fmt = 3; // PARTICLE
            } else {
                fmt = 1; // BLOCK (Pos, Col, UV0, UV2)
            }
        } else if (stride0 == 12) {
            fmt = 4; // POSITION
        } else if (stride0 == 16) {
            fmt = 5; // POSITION_COLOR
        } else if (stride0 == 20) {
            if (attrCount >= 3 && attrs[1].format() == MetalityFFM.VTX_UBYTE4_NORM && attrs[2].format() == MetalityFFM.VTX_SHORT2) {
                fmt = 12; // POSITION_COLOR_LIGHTMAP
            } else if (attrCount >= 2 && attrs[1].format() == MetalityFFM.VTX_UBYTE4_NORM) {
                fmt = 11; // POSITION_COLOR_NORMAL
            } else {
                fmt = 6; // POSITION_TEX
            }
        } else if (stride0 == 24) {
            boolean line = attrCount >= 3 && attrs[1].format() == MetalityFFM.VTX_UBYTE4_NORM;
            fmt = line ? 11 : 7; // POSITION_COLOR_NORMAL_LINE_WIDTH : POSITION_TEX_COLOR
        } else {
            fmt = 1;
        }
        return (fmt & 0xFF) | ((strideWords & 0xFF) << 8) | (isMultidraw ? 0x10000 : 0);
    }

    private static float resolveDrawAlphaRef(IrisPackConfig cfg, String pName, boolean isSolidTerrain,
                                             boolean section) {
        if (isSolidTerrain) return -1.0f;
        if (pName.contains("text_background")) return -1.0f;
        if (pName.contains("text")) return 0.05f;
        if (pName.contains("cutout") && !pName.contains("entity") && !pName.contains("armor") && !pName.contains("item")) {
            return cfg == null ? 0.1f
                    : IrisAlphaTest.cutout(cfg.alphaTestThresholds(), cfg.worldPrefix(), section, false);
        }
        if (pName.contains("entity") || pName.contains("armor") || pName.contains("item")) {
            if (pName.contains("translucent")) return 0.01f;
            if (pName.contains("solid")) return -1.0f;
            if (cfg != null) {
                Float f = cfg.alphaTestThresholds().get("gbuffers_entities");
                if (f != null) return f;
            }
            return 0.1f;
        }
        return -1.0f;
    }

    private static void maybeUpdateBlockIdGrid(
            DefaultMetalityEngine engine,
            LegacyIrisRuntimePack pack,
            ClientLevel level,
            int cx,
            int cy,
            int cz
    ) {
        var blockMap = pack.config().blockRules();
        if (blockMap == null || blockMap.isEmpty()) {
            gridPopulated = false;
            return;
        }
        int wantOrigX = ((cx >> 4) - 8) << 4;
        int wantOrigY = ((cy >> 4) - 4) << 4;
        int wantOrigZ = ((cz >> 4) - 8) << 4;
        long nowMs = System.nanoTime() / 1_000_000L;
        boolean shifted = Math.abs(wantOrigX - gridOriginX) >= 16
                || Math.abs(wantOrigY - gridOriginY) >= 16
                || Math.abs(wantOrigZ - gridOriginZ) >= 16;
        if (gridDirty || !gridPopulated || lastGridPack != pack || lastGridLevel.get() != level) {
            Mc263ChunkAdapter.fillIrisBlockIdGrid(level, blockMap, wantOrigX, wantOrigY, wantOrigZ, BLOCK_ID_GRID);
            lastGridLevel = new java.lang.ref.WeakReference<>(level);
            materialSweep.reset(nowMs);
        } else {
            // A shift publishes the overlap plus incoming sections immediately. Keep the sweep moving.
            var batch = materialSweep.next(nowMs);
            if (!shifted && batch.start() == batch.end()) return;
            Mc263ChunkAdapter.stageMaterialColumns(level, blockMap, wantOrigX, wantOrigY, wantOrigZ,
                    BLOCK_ID_GRID, batch.start(), batch.end(),
                    wantOrigX - gridOriginX, wantOrigY - gridOriginY, wantOrigZ - gridOriginZ);
            if (!shifted && !batch.complete()) return;
        }
        gridOriginX = wantOrigX;
        gridOriginY = wantOrigY;
        gridOriginZ = wantOrigZ;
        pack.uploadBlockIdGrid(wantOrigX, wantOrigY, wantOrigZ, BLOCK_ID_GRID);
        gridPopulated = true;
        gridDirty = false;
        lastGridPack = pack;
    }
    private static final class BridgeInputProvider implements IrisExpressionEvaluator.FrameInputProvider {
        float[] gbufMv = M16_GBUF_MV;
        float[] gbufMvInv = M16_GBUF_MV_INV;
        float[] gbufProj = M16_GBUF_PROJ;
        float[] gbufProjInv = M16_GBUF_PROJ_INV;
        float[] shadMv = M16_SHAD_MV;
        float[] shadMvInv = M16_SHAD_MV_INV;
        float[] shadProj = M16_SHAD_PROJ;
        float[] shadProjInv = M16_SHAD_PROJ_INV;
        final float[] camPos = new float[3];
        final float[] prevCamPos = new float[3];
        final float[] sunPos = new float[3];
        final float[] moonPos = new float[3];
        final float[] shadowLightPos = new float[3];
        final float[] upPos = new float[3];
        final float[] skyCol = new float[3];
        final float[] fogCol = new float[3];
        float viewW, viewH, aspectRatio, near, far, frameTime, frameTimeCounter;
        int frameCounter, worldTime, worldDay, moonPhase;
        float sunAngle, shadowAngle, rainStrength, wetness;
        int eyeBlockX, eyeSkyY, eyeSmoothX, eyeSmoothY, isEyeInWater;
        boolean moddedBiome;
        float eyeAltitude, blindness, nightVision, darkness, darknessLight, screenBrightness, endFlashIntensity;

        @Override public float[] gbufferModelView() { return gbufMv; }
        @Override public float[] gbufferModelViewInverse() { return gbufMvInv; }
        @Override public float[] gbufferProjection() { return gbufProj; }
        @Override public float[] gbufferProjectionInverse() { return gbufProjInv; }
        @Override public float[] shadowModelView() { return shadMv; }
        @Override public float[] shadowModelViewInverse() { return shadMvInv; }
        @Override public float[] shadowProjection() { return shadProj; }
        @Override public float[] shadowProjectionInverse() { return shadProjInv; }
        @Override public float[] cameraPosition() { return camPos; }
        @Override public float[] previousCameraPosition() { return prevCamPos; }
        @Override public float[] sunPosition() { return sunPos; }
        @Override public float[] moonPosition() { return moonPos; }
        @Override public float[] shadowLightPosition() { return shadowLightPos; }
        @Override public float[] upPosition() { return upPos; }
        @Override public float[] skyColor() { return skyCol; }
        @Override public float[] fogColor() { return fogCol; }
        @Override public float viewWidth() { return viewW; }
        @Override public float viewHeight() { return viewH; }
        @Override public float aspectRatio() { return aspectRatio; }
        @Override public float near() { return near; }
        @Override public float far() { return far; }
        @Override public float frameTime() { return frameTime; }
        @Override public float frameTimeCounter() { return frameTimeCounter; }
        @Override public int frameCounter() { return frameCounter; }
        @Override public int worldTime() { return worldTime; }
        @Override public int worldDay() { return worldDay; }
        @Override public int moonPhase() { return moonPhase; }
        @Override public float sunAngle() { return sunAngle; }
        @Override public float shadowAngle() { return shadowAngle; }
        @Override public float rainStrength() { return rainStrength; }
        @Override public float wetness() { return wetness; }
        @Override public int eyeBrightnessX() { return eyeBlockX; }
        @Override public int eyeBrightnessY() { return eyeSkyY; }
        @Override public int eyeBrightnessSmoothX() { return eyeSmoothX; }
        @Override public int eyeBrightnessSmoothY() { return eyeSmoothY; }
        @Override public int isEyeInWater() { return isEyeInWater; }
        @Override public float eyeAltitude() { return eyeAltitude; }
        @Override public float blindness() { return blindness; }
        @Override public float nightVision() { return nightVision; }
        @Override public float darknessFactor() { return darkness; }
        @Override public float darknessLightFactor() { return darknessLight; }
        @Override public float screenBrightness() { return screenBrightness; }
        float mood;
        @Override public float playerMood() { return mood; }
        @Override public float endFlashIntensity() { return endFlashIntensity; }
        int biome, category, precipitation;
        @Override public int biomeId() { return biome; }
        @Override public int biomeCategory() { return category; }
        @Override public int biomePrecipitation() { return precipitation; }
        boolean alive, onGround, sneaking, sprinting;
        @Override public boolean isAlive() { return alive; }
        @Override public boolean isOnGround() { return onGround; }
        @Override public boolean isSneaking() { return sneaking; }
        @Override public boolean isCurrentBiomeModded() { return moddedBiome; }
        @Override public boolean isSprinting() { return sprinting; }
    }
}
