package dev.metality.mc263;

import dev.metality.spi.GlslSpirvTranspilerSpi;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.mojang.renderpearl.api.device.GpuDebugOptions;
import dev.metality.api.shader.ShaderPackFormat;
import dev.metality.api.shader.ShaderPackService;
import dev.metality.backend.MetalGpuBuffer;
import dev.metality.backend.MetalGpuDevice;
import dev.metality.backend.MetalGpuTexture;
import dev.metality.impl.DefaultMetalityEngine;
import dev.metality.mc263.renderpearl.MetalDeviceBackend;
import dev.metality.mc263.renderpearl.MetalRenderPearlBackend;
import dev.metality.mc263.dh.FarTerrainOrder;
import dev.metality.mc263.shader.Mc263IrisBridge;
import dev.metality.nativebridge.MetalityFFM;
import dev.metality.shader.legacy.IrisExpressionEvaluator;
import dev.metality.shader.legacy.IrisPropertiesAndOptionParser.CustomUniformDecl;
import dev.metality.shader.legacy.IrisUniformLayout;
import dev.metality.shader.legacy.LegacyIrisRuntimePack;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

public final class LegacyIrisMetalExecutionTest {

    @TempDir
    Path tempDir;

    @Test
    void failedLegacyReplacementKeepsWorkingPackAndReloadPath() throws Exception {
        var backend = new MetalRenderPearlBackend(tempDir);
        backend.loadLibrary();
        var device = new MetalDeviceBackend(tempDir, new GpuDebugOptions(0, false, false, false, false));
        try {
            var engine = device.publicEngine();
            var service = engine.shaders();
            var good = tempDir.resolve("working");
            var broken = tempDir.resolve("broken");
            for (var root : List.of(good, broken)) {
                var shaders = Files.createDirectories(root.resolve("shaders"));
                Files.writeString(shaders.resolve("gbuffers_basic.vsh"), "void main() { gl_Position = ftransform(); }");
                Files.writeString(shaders.resolve("gbuffers_basic.fsh"), "void main() { gl_FragColor = vec4(1.0); }");
                Files.writeString(shaders.resolve("final.fsh"), root.equals(good)
                        ? "void main() { gl_FragColor = vec4(1.0); }"
                        : "void main() { gl_FragColor = missingSymbol; }");
            }
            var info = service.loadPack(good, 64, 64, 1f);
            var working = engine.activeLegacyPack();
            assertTrue(working.isReady());
            var failure = assertThrows(IllegalStateException.class,
                    () -> service.loadPack(broken, 128, 64, 1f, java.util.Map.of("DIAGNOSTIC", "1")));
            assertTrue(failure.getMessage().contains("final"), failure.getMessage());
            assertSame(working, engine.activeLegacyPack());
            assertTrue(working.isReady());
            assertEquals(info, service.activePackInfo().orElseThrow());
            assertEquals(good, service.activePackPath().orElseThrow());
            assertTrue(((dev.metality.shader.UnifiedShaderPackManager) service).currentOptionOverrides().isEmpty());
            Files.copy(good.resolve("shaders/final.fsh"), broken.resolve("shaders/final.fsh"),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            for (String key : List.of("texture.noise", "texture.gbuffers.gaux4", "customTexture.epWatermark")) {
                Files.writeString(broken.resolve("shaders/shaders.properties"), key + "=missing.png");
                var missing = assertThrows(IllegalStateException.class,
                        () -> service.loadPack(broken, 64, 64, 1f));
                assertTrue(missing.getMessage().contains("missing.png"), missing.getMessage());
                assertSame(working, engine.activeLegacyPack());
                assertTrue(working.isReady());
            }
            assertEquals(info.packName(), service.reloadActivePack().packName());
            var manager = engine.nativeShaders();
            var overworld = engine.activeLegacyPack();
            manager.selectLegacyDimension(0, 64, 64);
            assertSame(overworld, engine.activeLegacyPack());

            // A bad dimension-specific shader must fail even when a generic root shader works.
            var netherFinal = Files.createDirectories(good.resolve("shaders/world-1")).resolve("final.fsh");
            Files.writeString(netherFinal, "void main() { gl_FragColor = missingNetherSymbol; }");
            assertThrows(IllegalStateException.class, () -> manager.selectLegacyDimension(-1, 64, 64));
            assertSame(overworld, engine.activeLegacyPack());
            assertTrue(overworld.isReady());
            Files.writeString(netherFinal, "void main() { gl_FragColor = vec4(0.5); }");
            manager.selectLegacyDimension(-1, 64, 64);
            assertEquals("world-1/", engine.activeLegacyPack().config().worldPrefix());
            service.reloadActivePack();
            assertEquals("world-1/", engine.activeLegacyPack().config().worldPrefix());
            manager.selectLegacyDimension(1, 64, 64);
            assertEquals("world1/", engine.activeLegacyPack().config().worldPrefix());
            manager.selectLegacyDimension(0, 64, 64);
            assertEquals("world0/", engine.activeLegacyPack().config().worldPrefix());
        } finally {
            device.close();
        }
    }

    @Test
    void theOtherDimensionsAreCompiledBeforeTheFirstVisit() throws Exception {
        new MetalRenderPearlBackend(tempDir).loadLibrary();
        var device = new MetalDeviceBackend(tempDir, new GpuDebugOptions(0, false, false, false, false));
        try {
            var pack = tempDir.resolve("three-worlds");
            for (int id : new int[] {-1, 0, 1}) {
                var world = Files.createDirectories(pack.resolve("shaders/world" + id));
                Files.writeString(world.resolve("gbuffers_basic.vsh"), "void main() { gl_Position = ftransform(); }");
                Files.writeString(world.resolve("gbuffers_basic.fsh"), "void main() { gl_FragColor = vec4(" + id + ".0); }");
                Files.writeString(world.resolve("final.fsh"), "void main() { gl_FragColor = vec4(" + id + ".5); }");
            }
            var gpu = device.metalDevice();
            var compiler = new RecordingCompiler(gpu.glslTranspilerSpi().orElseThrow(), true);
            gpu.registerGlslTranspilerSpi(compiler);
            var manager = device.publicEngine().nativeShaders();
            manager.loadPack(pack, 64, 64, 1f);
            manager.awaitWarmUp();
            var early = java.util.Set.copyOf(compiler.sources.keySet());
            int libraries = gpu.sharedLibraryCount();
            for (int dimension : new int[] {-1, 1}) {
                compiler.sources.clear();
                manager.selectLegacyDimension(dimension, 64, 64);
                assertFalse(compiler.sources.isEmpty());
                assertTrue(early.containsAll(compiler.sources.keySet()), "dimension " + dimension + " was translated on arrival");
                assertEquals(libraries, gpu.sharedLibraryCount(), "dimension " + dimension + " was compiled by Metal on arrival");
            }
        } finally {
            device.close();
        }
    }

    @Test
    void quittingDoesNotWaitForAnotherDimensionsText() throws Exception {
        new MetalRenderPearlBackend(tempDir).loadLibrary();
        var device = new MetalDeviceBackend(tempDir, new GpuDebugOptions(0, false, false, false, false));
        var pack = tempDir.resolve("two-worlds");
        for (int id : new int[] {-1, 0}) {
            var world = Files.createDirectories(pack.resolve("shaders/world" + id));
            Files.writeString(world.resolve("gbuffers_basic.vsh"), "void main() { gl_Position = ftransform(); }");
            Files.writeString(world.resolve("gbuffers_basic.fsh"), "void main() { gl_FragColor = vec4(1.0); }");
            Files.writeString(world.resolve("final.fsh"), "void main() { gl_FragColor = vec4(1.0); }");
        }
        var manager = device.publicEngine().nativeShaders();
        var field = manager.getClass().getDeclaredField("preparedText");
        field.setAccessible(true);
        Thread quit;
        // Holding the text cache keeps the background thread inside text preparation for as long as the test wants.
        synchronized (field.get(manager)) {
            manager.loadPack(pack, 64, 64, 1f);
            quit = Thread.ofPlatform().daemon().start(device::close);
            assertTrue(quit.join(java.time.Duration.ofSeconds(5)), "quitting waited for the background text");
        }
    }

    private static final class RecordingCompiler implements GlslSpirvTranspilerSpi {
        private final GlslSpirvTranspilerSpi delegate;
        private final boolean concurrent;
        private final java.util.Map<String, Integer> sources = new java.util.concurrent.ConcurrentHashMap<>();
        private final java.util.Set<Long> threads = java.util.concurrent.ConcurrentHashMap.newKeySet();

        RecordingCompiler(GlslSpirvTranspilerSpi delegate, boolean concurrent) {
            this.delegate = delegate;
            this.concurrent = concurrent;
        }

        @Override public boolean supportsConcurrentTranslation() {
            return concurrent && delegate.supportsConcurrentTranslation();
        }

        @Override public TranspiledMsl transpileLegacyGlslToMsl(
                String label, ShaderStage stage, String source, boolean stripDiscard) {
            return transpileLegacyGlslToMsl(label, stage, source, stripDiscard, false);
        }

        @Override public TranspiledMsl transpileLegacyGlslToMsl(
                String label, ShaderStage stage, String source, boolean stripDiscard, boolean fp16) {
            threads.add(Thread.currentThread().threadId());
            var result = delegate.transpileLegacyGlslToMsl(label, stage, source, stripDiscard, fp16);
            try {
                var digest = java.security.MessageDigest.getInstance("SHA-256");
                digest.update(source.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                digest.update((byte) 0);
                var hash = digest.digest(result.mslSource().getBytes(java.nio.charset.StandardCharsets.UTF_8));
                String key = label + ":" + stage + ":" + stripDiscard + ":" + fp16;
                sources.merge(key + ":" + java.util.HexFormat.of().formatHex(hash), 1, Integer::sum);
            } catch (java.security.NoSuchAlgorithmException e) {
                throw new AssertionError(e);
            }
            return result;
        }
    }

    @Test
    @org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable(named = "METALITY_UNBOUND_TEST_PACK", matches = ".+")
    void endWaterProgramsCompileWithLocalPack() throws Exception {
        var backend = new MetalRenderPearlBackend(tempDir);
        backend.loadLibrary();
        var device = new MetalDeviceBackend(tempDir, new GpuDebugOptions(0, false, false, false, false));
        try {
            var root = java.nio.file.Path.of(System.getenv("METALITY_UNBOUND_TEST_PACK"));
            var props = new java.util.Properties();
            try (var reader = Files.newBufferedReader(root.resolveSibling(root.getFileName() + ".txt"))) {
                props.load(reader);
            }
            var overrides = new java.util.HashMap<String, String>();
            props.stringPropertyNames().forEach(k -> overrides.put(k, props.getProperty(k)));
            var gpu = device.metalDevice();
            var compiler = gpu.glslTranspilerSpi().orElseThrow();
            var serial = new RecordingCompiler(compiler, false);
            var parallel = new RecordingCompiler(compiler, true);
            for (var probe : java.util.List.of(serial, parallel)) {
                gpu.registerGlslTranspilerSpi(probe);
                var end = dev.metality.shader.legacy.LegacyIrisPackLoader.load(
                        gpu, root, 256, 144, 1f, overrides, 1);
                try (var pack = end.runtimePack()) {
                    assertTrue(pack.isReady());
                    assertEquals("world1/", pack.config().worldPrefix());
                }
            }
            assertEquals(68, serial.sources.values().stream().mapToInt(Integer::intValue).sum());
            assertEquals(serial.sources, parallel.sources);
            assertEquals(1, serial.threads.size());
            if (Runtime.getRuntime().availableProcessors() > 1) {
                assertTrue(parallel.threads.size() > 1);
            }
        } finally {
            device.close();
        }
    }

    @Test
    void testIrisExpressionEvaluatorAccuracy() {
        List<CustomUniformDecl> decls = List.of(
                new CustomUniformDecl(false, "float", "isDay", "if(sunPosition.y > 0.0, 1.0, 0.0)"),
                new CustomUniformDecl(true, "float", "daySmooth", "smooth(isDay, 1.0, 1.0)"),
                new CustomUniformDecl(true, "vec3", "sunColorBoost", "vec3(skyColor.r * 2.0, in(moonPhase, 0, 2, 4), gbufferModelView.1.1)")
        );
        IrisExpressionEvaluator eval = new IrisExpressionEvaluator(decls);
        assertTrue(eval.uniformSlots().containsKey("daySmooth"));
        assertTrue(eval.uniformSlots().containsKey("sunColorBoost"));

        float[] identityMat = {
                1, 0, 0, 0,
                0, 2, 0, 0,
                0, 0, 1, 0,
                0, 0, 0, 1
        };
        IrisExpressionEvaluator.FrameInputProvider inputs = new IrisExpressionEvaluator.FrameInputProvider() {
            @Override public float[] gbufferModelView() { return identityMat; }
            @Override public float[] gbufferModelViewInverse() { return identityMat; }
            @Override public float[] gbufferProjection() { return identityMat; }
            @Override public float[] gbufferProjectionInverse() { return identityMat; }
            @Override public float[] shadowModelView() { return identityMat; }
            @Override public float[] shadowModelViewInverse() { return identityMat; }
            @Override public float[] shadowProjection() { return identityMat; }
            @Override public float[] shadowProjectionInverse() { return identityMat; }
            @Override public float[] cameraPosition() { return new float[]{0f, 64f, 0f}; }
            @Override public float[] previousCameraPosition() { return new float[]{0f, 64f, 0f}; }
            @Override public float[] sunPosition() { return new float[]{0f, 50f, -50f}; }
            @Override public float[] moonPosition() { return new float[]{0f, -50f, 50f}; }
            @Override public float[] shadowLightPosition() { return new float[]{0f, 50f, -50f}; }
            @Override public float[] upPosition() { return new float[]{0f, 100f, 0f}; }
            @Override public float[] skyColor() { return new float[]{0.35f, 0.65f, 1.0f}; }
            @Override public float[] fogColor() { return new float[]{0.6f, 0.75f, 0.95f}; }
            @Override public float viewWidth() { return 1280f; }
            @Override public float viewHeight() { return 720f; }
            @Override public float aspectRatio() { return 16f / 9f; }
            @Override public float near() { return 0.05f; }
            @Override public float far() { return 256f; }
            @Override public float frameTime() { return 0.016f; }
            @Override public float frameTimeCounter() { return 10.0f; }
            @Override public int frameCounter() { return 100; }
            @Override public int worldTime() { return 6000; }
            @Override public int worldDay() { return 1; }
            @Override public int moonPhase() { return 2; }
            @Override public float sunAngle() { return 0.25f; }
            @Override public float shadowAngle() { return 0.25f; }
            @Override public float rainStrength() { return 0.0f; }
            @Override public float wetness() { return 0.0f; }
            @Override public int eyeBrightnessX() { return 0; }
            @Override public int eyeBrightnessY() { return 240; }
            @Override public int eyeBrightnessSmoothX() { return 0; }
            @Override public int eyeBrightnessSmoothY() { return 240; }
            @Override public int isEyeInWater() { return 0; }
            @Override public float eyeAltitude() { return 64f; }
            @Override public float blindness() { return 0f; }
            @Override public float nightVision() { return 0f; }
            @Override public float darknessFactor() { return 0f; }
            @Override public float darknessLightFactor() { return 0f; }
            @Override public float screenBrightness() { return 0.5f; }
            @Override public float playerMood() { return 0f; }
            @Override public float endFlashIntensity() { return 0f; }
            @Override public int biomeId() { return 1; }
            @Override public int biomeCategory() { return 0; }
            @Override public int biomePrecipitation() { return 1; }
            @Override public boolean isAlive() { return true; }
        };

        float[] out = new float[256];
        eval.evaluateAll(inputs, out);
        int daySlot = eval.uniformSlots().get("daySmooth").slotIndex();
        int vecSlot = eval.uniformSlots().get("sunColorBoost").slotIndex();
        assertEquals(1.0f, out[daySlot * 4], 1e-4f);
        assertEquals(0.70f, out[vecSlot * 4], 1e-4f);
        assertEquals(1.0f, out[vecSlot * 4 + 1], 1e-4f);
        assertEquals(2.0f, out[vecSlot * 4 + 2], 1e-4f);
    }

    @Test
    void testRealWorldIrisPacksFullMetalCompilationAndRendering() throws Exception {
        MetalRenderPearlBackend gpuBackend = new MetalRenderPearlBackend(tempDir);
        gpuBackend.loadLibrary();
        MetalDeviceBackend backendDevice = new MetalDeviceBackend(tempDir, new GpuDebugOptions(0, false, false, false, false));
        try {
            DefaultMetalityEngine engine = backendDevice.publicEngine();
            MetalGpuDevice gpu = backendDevice.metalDevice();
            MetalityFFM ffm = gpu.ffm();

            List<Path> candidatePacks = new ArrayList<>();
            String exampleLegacy = System.getProperty("metality.legacy.example.pack");
            if (exampleLegacy != null && !exampleLegacy.isBlank()) {
                candidatePacks.add(Path.of(exampleLegacy));
            }
            Path home = Path.of(System.getProperty("user.home"));
            Path previewPacks = home.resolve("Library/Application Support/PrismLauncher/instances/metality-preview/minecraft/shaderpacks");
            Path inst263Packs = home.resolve("Library/Application Support/PrismLauncher/instances/26.3/minecraft/shaderpacks");
            List<Path> externalCandidates = List.of(
                    previewPacks.resolve("ComplementaryReimagined_r5"),
                    previewPacks.resolve("Solas-Shader-V3"),
                    inst263Packs.resolve("ComplementaryUnbound_r5.9.3.zip"),
                    inst263Packs.resolve("Solas Shader V3.9.zip"),
                    inst263Packs.resolve("Bliss_v2.1.2_(Chocapic13_Shaders_edit).zip")
            );
            for (Path p : externalCandidates) {
                if (Files.exists(p)) {
                    candidatePacks.add(p);
                }
            }
            assertFalse(candidatePacks.isEmpty(), "Expected at least iris-aurora-legacy pack");

            final int w = 1280;
            final int h = 720;

            try (MetalGpuTexture outColor = gpu.createTexture(w, h, 1, MetalityFFM.FORMAT_RGBA16_FLOAT,
                    MetalityFFM.TEX_USAGE_RENDER_TARGET | MetalityFFM.TEX_USAGE_SAMPLED);
                 MetalGpuTexture outDepth = gpu.createTexture(w, h, 1, MetalityFFM.FORMAT_DEPTH32_FLOAT,
                    MetalityFFM.TEX_USAGE_RENDER_TARGET | MetalityFFM.TEX_USAGE_SAMPLED);
                 MetalGpuTexture atlasTex = createSolidTestTexture(gpu, (byte) 110, (byte) 168, (byte) 84, (byte) 255);
                 MetalGpuTexture lmTex = createSolidTestTexture(gpu, (byte) 235, (byte) 230, (byte) 220, (byte) 255);
                 MetalGpuBuffer vb0 = createPaddedTestTerrainQuadBuffer(gpu);
                 MetalGpuBuffer idxBuf = createQuadIndexBuffer(gpu);
                 MetalGpuBuffer readback = gpu.createBuffer((long) w * h * 8L, false);
                 Arena uboArena = Arena.ofConfined()) {

                long linearSampler = gpu.getOrCreateSamplerEx(false, false, false, false, 1, 0.0f);
                MemorySegment frameUbo = uboArena.allocate(IrisUniformLayout.FRAME_UBO_BYTES, 16);
                MemorySegment drawUbo = uboArena.allocate(IrisUniformLayout.DRAW_UBO_BYTES, 16);
                populateTestUniforms(frameUbo, drawUbo, w, h);

                for (Path packPath : candidatePacks) {
                    long loadStartNs = System.nanoTime();
                    ShaderPackService.ActivePackInfo info = engine.shaders().loadPack(packPath, w, h, 1.0f);
                    double loadMs = (System.nanoTime() - loadStartNs) / 1_000_000.0;

                    assertEquals(ShaderPackFormat.LEGACY_IRIS_GLSL, info.format(), packPath.getFileName().toString());
                    assertTrue(engine.isLegacyIrisRuntimeReady(),
                            () -> "Legacy Iris runtime NOT ready for " + packPath.getFileName()
                                    + " errors=" + (engine.activeLegacyPack() != null ? engine.activeLegacyPack().passCompileErrors() : "null"));

                    LegacyIrisRuntimePack pack = engine.activeLegacyPack();
                    assertNotNull(pack);
                    assertTrue(pack.compiledGbufferPasses() >= 1, packPath + " gbuffer=" + pack.compiledGbufferPasses());
                    assertTrue(pack.compiledFinalPasses() >= 1, packPath + " final=" + pack.compiledFinalPasses());

                    // Execute warm-up + measured GPU frames
                    for (int frame = 0; frame < 6; ++frame) {
                        gpu.beginFrame();
                        assertTrue(pack.frameBegin(MemorySegment.NULL, w, h, frameUbo),
                                "frameBegin failed for " + packPath.getFileName());
                        if (pack.hasShadowShader()) {
                            // Leave a sky gbuffer encoder open (matching SkyRenderer externallyManaged RenderPass)
                            assertTrue(pack.gbufferBeginDraw(
                                    LegacyIrisRuntimePack.SLOT_SKYBASIC,
                                    MetalityFFM.DEPTH_GREATER,
                                    false,
                                    MetalityFFM.CULL_NONE,
                                    false,
                                    MetalityFFM.BLEND_OPAQUE,
                                    drawUbo,
                                    vb0.handle(), 0L,
                                    0L, 0L,
                                    atlasTex.handle(), linearSampler,
                                    lmTex.handle(), linearSampler,
                                    0L
                            ), "sky gbufferBeginDraw failed for " + packPath.getFileName());
                            ffm.cmdDrawIndexedInstanced(gpu.nativeContext(), idxBuf.handle(), 0L, 6, false, 1, 0, 0);

                            // Regression: skytextured (Moon stage=5) with BlendFunction.OVERLAY additive blend
                            final int overlayBlend = MetalityFFM.CUSTOM_BLEND_FLAG | 6 | (1 << 4) | (1 << 8);
                            IrisUniformLayout.writeIvec4(drawUbo, 480, 5, 0, 0, 6 | (5 << 8));
                            assertTrue(pack.gbufferBeginDraw(
                                    LegacyIrisRuntimePack.SLOT_SKYTEXTURED,
                                    MetalityFFM.DEPTH_GREATER,
                                    false,
                                    MetalityFFM.CULL_NONE,
                                    false,
                                    overlayBlend,
                                    drawUbo,
                                    vb0.handle(), 0L,
                                    0L, 0L,
                                    atlasTex.handle(), linearSampler,
                                    lmTex.handle(), linearSampler,
                                    0L
                            ), "skytextured OVERLAY gbufferBeginDraw failed for " + packPath.getFileName());
                            ffm.cmdDrawIndexedInstanced(gpu.nativeContext(), idxBuf.handle(), 0L, 6, false, 1, 0, 0);
                            IrisUniformLayout.writeIvec4(drawUbo, 480, 8, 0, 0, 1 | (7 << 8));

                            if (frame > 0) {
                                assertTrue(pack.shadowBeginDraw(
                                        true, MetalityFFM.CULL_NONE, drawUbo,
                                        vb0.handle(), 0L, 0L, 0L,
                                        atlasTex.handle(), linearSampler,
                                        lmTex.handle(), linearSampler
                                ), "shadowBeginDraw failed for " + packPath.getFileName());
                                ffm.cmdDrawIndexedInstanced(gpu.nativeContext(), idxBuf.handle(), 0L, 6, false, 1, 0, 0);
                            }
                            // Frame 0 exercises 0 opaque shadow draws with sky encoder still open
                            pack.shadowSnapshotOpaque();
                            pack.shadowEnd();
                        }
                        assertTrue(pack.gbufferBeginDraw(
                                LegacyIrisRuntimePack.SLOT_TERRAIN_SOLID,
                                MetalityFFM.DEPTH_GREATER,
                                true,
                                MetalityFFM.CULL_NONE,
                                true,
                                MetalityFFM.BLEND_OPAQUE,
                                drawUbo,
                                vb0.handle(), 0L,
                                0L, 0L,
                                atlasTex.handle(), linearSampler,
                                lmTex.handle(), linearSampler,
                                0L
                        ), "gbufferBeginDraw failed for " + packPath.getFileName());
                        ffm.cmdDrawIndexedInstanced(gpu.nativeContext(), idxBuf.handle(), 0L, 6, false, 1, 0, 0);

                        // Regression: entities with true zero entityColor + translucent water with unaligned baseVertex=1,2,3
                        assertTrue(pack.gbufferBeginDraw(
                                LegacyIrisRuntimePack.SLOT_ENTITIES,
                                MetalityFFM.DEPTH_GREATER,
                                true,
                                MetalityFFM.CULL_NONE,
                                false,
                                MetalityFFM.BLEND_OPAQUE,
                                drawUbo,
                                vb0.handle(), 0L,
                                0L, 0L,
                                atlasTex.handle(), linearSampler,
                                lmTex.handle(), linearSampler,
                                0L
                        ), "entities gbufferBeginDraw failed for " + packPath.getFileName());
                        ffm.cmdDrawIndexedInstanced(gpu.nativeContext(), idxBuf.handle(), 0L, 6, false, 1, 0, 0);

                        assertTrue(pack.gbufferBeginDraw(
                                LegacyIrisRuntimePack.SLOT_WATER,
                                MetalityFFM.DEPTH_GREATER,
                                true,
                                MetalityFFM.CULL_NONE,
                                false,
                                MetalityFFM.BLEND_ALPHA,
                                drawUbo,
                                vb0.handle(), 0L,
                                0L, 0L,
                                atlasTex.handle(), linearSampler,
                                lmTex.handle(), linearSampler,
                                0L
                        ), "water gbufferBeginDraw failed for " + packPath.getFileName());
                        for (int bv = 1; bv <= 3; ++bv) {
                            ffm.cmdDrawIndexedInstanced(gpu.nativeContext(), idxBuf.handle(), 0L, 6, false, 1, bv, 0);
                        }
                        ffm.cmdEndRenderPass(gpu.nativeContext());
                        assertTrue(pack.executeDeferred(), "executeDeferred failed for " + packPath.getFileName());
                        assertTrue(pack.executeCompositeAndFinal(outColor.handle(), outDepth.handle()),
                                "executeCompositeAndFinal failed for " + packPath.getFileName());
                        if (frame == 5) {
                            gpu.commandEncoder().copyTextureToBuffer(outColor, readback, 0L, w * 8, w, h);
                        }
                        long fid = gpu.endFrame(false);
                        assertTrue(gpu.waitFrameComplete(fid, 5000L));
                    }

                    // Benchmark 10 frames steady-state
                    long benchStartNs = System.nanoTime();
                    for (int frame = 0; frame < 10; ++frame) {
                        gpu.beginFrame();
                        pack.frameBegin(MemorySegment.NULL, w, h, frameUbo);
                        pack.gbufferBeginDraw(
                                LegacyIrisRuntimePack.SLOT_TERRAIN_SOLID,
                                MetalityFFM.DEPTH_GREATER,
                                true,
                                MetalityFFM.CULL_NONE,
                                true,
                                MetalityFFM.BLEND_OPAQUE,
                                drawUbo,
                                vb0.handle(), 0L, 0L, 0L,
                                atlasTex.handle(), linearSampler, lmTex.handle(), linearSampler, 0L
                        );
                        ffm.cmdDrawIndexedInstanced(gpu.nativeContext(), idxBuf.handle(), 0L, 6, false, 1, 0, 0);
                        ffm.cmdEndRenderPass(gpu.nativeContext());
                        pack.executeDeferred();
                        pack.executeCompositeAndFinal(outColor.handle(), outDepth.handle());
                        long fid = gpu.endFrame(false);
                        assertTrue(gpu.waitFrameComplete(fid, 5000L));
                    }
                    double avgFrameMs = (System.nanoTime() - benchStartNs) / (10.0 * 1_000_000.0);

                    // Benchmark steady-state at Retina 2560x1440
                    double avg1440pMs;
                    try (MetalGpuTexture outColor1440 = gpu.createTexture(
                                    2560, 1440, 1, MetalityFFM.FORMAT_RGBA16_FLOAT,
                                    MetalityFFM.TEX_USAGE_RENDER_TARGET | MetalityFFM.TEX_USAGE_SAMPLED);
                         MetalGpuTexture outDepth1440 = gpu.createTexture(
                                    2560, 1440, 1, MetalityFFM.FORMAT_DEPTH32_FLOAT,
                                    MetalityFFM.TEX_USAGE_RENDER_TARGET | MetalityFFM.TEX_USAGE_SAMPLED)) {
                        for (int frame = 0; frame < 2; ++frame) {
                            gpu.beginFrame();
                            pack.frameBegin(MemorySegment.NULL, 2560, 1440, frameUbo);
                            pack.gbufferBeginDraw(
                                    LegacyIrisRuntimePack.SLOT_TERRAIN_SOLID,
                                    MetalityFFM.DEPTH_GREATER, true, MetalityFFM.CULL_NONE,
                                    true, MetalityFFM.BLEND_OPAQUE, drawUbo,
                                    vb0.handle(), 0L, 0L, 0L,
                                    atlasTex.handle(), linearSampler, lmTex.handle(), linearSampler, 0L
                            );
                            ffm.cmdDrawIndexedInstanced(gpu.nativeContext(), idxBuf.handle(), 0L, 6, false, 1, 0, 0);
                            ffm.cmdEndRenderPass(gpu.nativeContext());
                            pack.executeDeferred();
                            pack.executeCompositeAndFinal(outColor1440.handle(), outDepth1440.handle());
                            long fid = gpu.endFrame(false);
                            assertTrue(gpu.waitFrameComplete(fid, 5000L));
                        }
                        long bench1440StartNs = System.nanoTime();
                        for (int frame = 0; frame < 6; ++frame) {
                            gpu.beginFrame();
                            pack.frameBegin(MemorySegment.NULL, 2560, 1440, frameUbo);
                            pack.gbufferBeginDraw(
                                    LegacyIrisRuntimePack.SLOT_TERRAIN_SOLID,
                                    MetalityFFM.DEPTH_GREATER, true, MetalityFFM.CULL_NONE,
                                    true, MetalityFFM.BLEND_OPAQUE, drawUbo,
                                    vb0.handle(), 0L, 0L, 0L,
                                    atlasTex.handle(), linearSampler, lmTex.handle(), linearSampler, 0L
                            );
                            ffm.cmdDrawIndexedInstanced(gpu.nativeContext(), idxBuf.handle(), 0L, 6, false, 1, 0, 0);
                            ffm.cmdEndRenderPass(gpu.nativeContext());
                            pack.executeDeferred();
                            pack.executeCompositeAndFinal(outColor1440.handle(), outDepth1440.handle());
                            long fid = gpu.endFrame(false);
                            assertTrue(gpu.waitFrameComplete(fid, 5000L));
                        }
                        avg1440pMs = (System.nanoTime() - bench1440StartNs) / (6.0 * 1_000_000.0);
                    }

                    // Inspect output pixels (RGBA16F)
                    MemorySegment seg = readback.cpuSegment();
                    int nanCount = 0;
                    double lumaSum = 0.0;
                    int sampleCount = 0;
                    double topSkyLuma = 0.0;
                    double bottomTerrainLuma = 0.0;
                    int skySamples = 0;
                    int terrainSamples = 0;
                    for (int y = 0; y < h; y += 16) {
                        for (int x = 0; x < w; x += 16) {
                            long off = ((long) y * w + x) * 8L;
                            float r = Float.float16ToFloat(seg.get(ValueLayout.JAVA_SHORT, off));
                            float g = Float.float16ToFloat(seg.get(ValueLayout.JAVA_SHORT, off + 2L));
                            float b = Float.float16ToFloat(seg.get(ValueLayout.JAVA_SHORT, off + 4L));
                            if (!Float.isFinite(r) || !Float.isFinite(g) || !Float.isFinite(b)) {
                                ++nanCount;
                                continue;
                            }
                            double luma = Math.max(0.0, 0.2126 * r + 0.7152 * g + 0.0722 * b);
                            lumaSum += luma;
                            ++sampleCount;
                            if (y < h / 4) {
                                topSkyLuma += luma;
                                ++skySamples;
                            } else if (y > (h * 3) / 4) {
                                bottomTerrainLuma += luma;
                                ++terrainSamples;
                            }
                        }
                    }
                    double avgLuma = sampleCount > 0 ? lumaSum / sampleCount : 0.0;
                    double skyLuma = skySamples > 0 ? topSkyLuma / skySamples : 0.0;
                    double terrLuma = terrainSamples > 0 ? bottomTerrainLuma / terrainSamples : 0.0;

                    System.out.printf(
                            "[LegacyIrisTest] pack=%s loadMs=%.1f shadow=%d gbuf=%d def=%d comp=%d final=%d failed=%d inlinedSamplers=%d fp16Ops=%d avgFrameMs=%.2f avg1440pMs=%.2f avgLuma=%.4f sky=%.4f terr=%.4f%n",
                            packPath.getFileName(), loadMs,
                            pack.compiledShadowPasses(), pack.compiledGbufferPasses(), pack.compiledDeferredPasses(),
                            pack.compiledCompositePasses(), pack.compiledFinalPasses(), pack.failedPasses(),
                            pack.inlinedSamplersTotal(), pack.relaxedFp16DecorationsTotal(),
                            avgFrameMs, avg1440pMs, avgLuma, skyLuma, terrLuma
                    );
                    if (!pack.passCompileErrors().isEmpty()) {
                        for (String err : pack.passCompileErrors()) {
                            System.out.println("  [PassErr] " + err);
                        }
                    }

                    assertEquals(0, pack.failedPasses(), packPath.getFileName() + " had failed passes: " + pack.passCompileErrors());
                    assertEquals(0, nanCount, packPath.getFileName() + " produced NaN/Inf pixels!");
                    assertTrue(avgLuma > 0.002,
                            packPath.getFileName() + " rendered near-black frame (avgLuma=" + avgLuma + ")");
                    if (packPath.getFileName().toString().contains("Complementary")) {
                        assertEquals(0, pack.inlinedSamplersTotal(),
                                packPath.getFileName() + " must fit all active samplers under 16 slots without inlining");
                    }
                    if (!packPath.getFileName().toString().contains("aurora")) {
                        assertTrue(pack.hasShadowShader() && pack.compiledShadowPasses() >= 1,
                                packPath.getFileName() + " expected compiled real shadow shader pass");
                    }
                }
            }
        } finally {
            backendDevice.close();
        }
    }

    private static MetalGpuTexture createSolidTestTexture(
            MetalGpuDevice gpu, byte r, byte g, byte b, byte a
    ) {
        MetalGpuTexture tex = gpu.createTexture(16, 16, 1, MetalityFFM.FORMAT_RGBA8_UNORM, MetalityFFM.TEX_USAGE_SAMPLED);
        ByteBuffer px = ByteBuffer.allocateDirect(16 * 16 * 4);
        for (int i = 0; i < 16 * 16; ++i) {
            px.put(r).put(g).put(b).put(a);
        }
        px.flip();
        gpu.commandEncoder().writeToTexture(tex, 0, 0, 0, 16, 16, px, 16 * 4);
        return tex;
    }

    private static MetalGpuBuffer createPaddedTestTerrainQuadBuffer(MetalGpuDevice gpu) {
        // 7 vertices so baseVertex = 0, 1, 2, 3 all have 4 valid quad vertices (7 * 28 bytes = 196B)
        MetalGpuBuffer buf = gpu.createBuffer(7L * 28L, true);
        ByteBuffer bb = ByteBuffer.allocateDirect(7 * 28).order(ByteOrder.nativeOrder());
        float[][] pos = {
                {-40f, -4f, -40f},
                {-40f, -4f,  40f},
                { 40f, -4f,  40f},
                { 40f, -4f, -40f},
                {-40f, -4f, -40f},
                {-40f, -4f,  40f},
                { 40f, -4f,  40f}
        };
        float[][] uvs = {{0f, 0f}, {0f, 1f}, {1f, 1f}, {1f, 0f}, {0f, 0f}, {0f, 1f}, {1f, 1f}};
        for (int i = 0; i < 7; ++i) {
            bb.putFloat(pos[i][0]).putFloat(pos[i][1]).putFloat(pos[i][2]);
            bb.put((byte) 160).put((byte) 220).put((byte) 140).put((byte) 255);
            bb.putFloat(uvs[i][0]).putFloat(uvs[i][1]);
            bb.putShort((short) 0).putShort((short) 240);
        }
        bb.flip();
        buf.writeBytes(bb, 0L);
        return buf;
    }

    private static MetalGpuBuffer createQuadIndexBuffer(MetalGpuDevice gpu) {
        MetalGpuBuffer buf = gpu.createBuffer(24L, true);
        ByteBuffer bb = ByteBuffer.allocateDirect(24).order(ByteOrder.nativeOrder());
        bb.putInt(0).putInt(1).putInt(2).putInt(0).putInt(2).putInt(3);
        bb.flip();
        buf.writeBytes(bb, 0L);
        return buf;
    }

    private static void populateTestUniforms(MemorySegment frameUbo, MemorySegment drawUbo, int w, int h) {
        Matrix4f mv = new Matrix4f().lookAt(0f, 0f, 0f, 0f, -0.35f, -1f, 0f, 1f, 0f);
        Matrix4f mvInv = new Matrix4f(mv).invert();
        Matrix4f proj = new Matrix4f().perspective((float) Math.toRadians(70.0), (float) w / h, 0.05f, 256.0f);
        Matrix4f projInv = new Matrix4f(proj).invert();
        Matrix4f mvp = new Matrix4f(proj).mul(mv);

        float sunAngle = 0.25f;
        float shadowAngle = 0.25f;
        float rotRad = (float) Math.toRadians(-40.0);
        Vector3f sunWorld = new Vector3f(0.0f, (float) Math.cos(rotRad), -(float) Math.sin(rotRad)).normalize();
        Matrix4f shadMv = new Matrix4f()
                .translate(0f, 0f, -100f)
                .rotateX((float) Math.toRadians(90.0))
                .rotateX(rotRad);
        Matrix4f shadMvInv = new Matrix4f(shadMv).invert();
        Matrix4f shadProj = new Matrix4f().ortho(-128f, 128f, -128f, 128f, 0.05f, 256f, false);
        Matrix4f shadProjInv = new Matrix4f(shadProj).invert();

        float[] m16 = new float[16];
        float[] ident = {1,0,0,0, 0,1,0,0, 0,0,1,0, 0,0,0,1};
        float[] lmMat = {
                1f / 256f, 0, 0, 0,
                0, 1f / 256f, 0, 0,
                0, 0, 1f, 0,
                1f / 32f, 1f / 32f, 0, 1f
        };
        IrisUniformLayout.writeMat4(frameUbo, 0, mv.get(m16));
        IrisUniformLayout.writeMat4(frameUbo, 64, mvInv.get(m16));
        IrisUniformLayout.writeMat4(frameUbo, 128, proj.get(m16));
        IrisUniformLayout.writeMat4(frameUbo, 192, projInv.get(m16));
        IrisUniformLayout.writeMat4(frameUbo, 256, mv.get(m16));
        IrisUniformLayout.writeMat4(frameUbo, 320, proj.get(m16));
        IrisUniformLayout.writeMat4(frameUbo, 384, shadMv.get(m16));
        IrisUniformLayout.writeMat4(frameUbo, 448, shadMvInv.get(m16));
        IrisUniformLayout.writeMat4(frameUbo, 512, shadProj.get(m16));
        IrisUniformLayout.writeMat4(frameUbo, 576, shadProjInv.get(m16));
        IrisUniformLayout.writeMat4(frameUbo, 640, mvp.get(m16));

        Vector3f vsSun = mv.transformDirection(sunWorld, new Vector3f()).mul(100f);
        Vector3f vsUp = mv.transformDirection(new Vector3f(0f, 1f, 0f), new Vector3f()).mul(100f);
        IrisUniformLayout.writeVec4(frameUbo, 768, 0f, 70f, 0f, 15.0f);
        IrisUniformLayout.writeVec4(frameUbo, 784, 0f, 70f, 0f, 0.016f);
        IrisUniformLayout.writeVec4(frameUbo, 800, vsSun.x, vsSun.y, vsSun.z, 0.25f);
        IrisUniformLayout.writeVec4(frameUbo, 816, -vsSun.x, -vsSun.y, -vsSun.z, 0.25f);
        IrisUniformLayout.writeVec4(frameUbo, 832, vsSun.x, vsSun.y, vsSun.z, 0.0f);
        IrisUniformLayout.writeVec4(frameUbo, 848, vsUp.x, vsUp.y, vsUp.z, 0.0f);
        IrisUniformLayout.writeVec4(frameUbo, 864, 0.42f, 0.68f, 1.0f, (float) w / h);
        IrisUniformLayout.writeVec4(frameUbo, 880, 0.58f, 0.78f, 0.98f, 180f);
        IrisUniformLayout.writeVec4(frameUbo, 896, 256f, 0.01f, 0.05f, 256f);
        IrisUniformLayout.writeVec4(frameUbo, 912, w, h, 0.5f, 70f);
        IrisUniformLayout.writeVec4(frameUbo, 928, 0f, 0f, 0f, 0f);
        IrisUniformLayout.writeVec4(frameUbo, 944, 0f, -0.35f, -1f, 0f);
        IrisUniformLayout.writeVec4(frameUbo, 960, 0f, 70f, 0f, 192f);
        IrisUniformLayout.writeVec4(frameUbo, 976, 0f, 0f, 0f, 0.5f);
        IrisUniformLayout.writeVec4(frameUbo, 992, 0f, 0f, 0f, 0f);
        IrisUniformLayout.writeVec4(frameUbo, 1008, 0f, 0f, 0f, 0f);
        IrisUniformLayout.writeVec4(frameUbo, 1024, 0f, 0f, 0f, 0f);
        IrisUniformLayout.writeVec4(frameUbo, 1040, 0f, 0f, 1024f, 512f);

        IrisUniformLayout.writeIvec4(frameUbo, 1056, 6000, 1, 0, 10);
        IrisUniformLayout.writeIvec4(frameUbo, 1072, 0, 0, 240, 0);
        IrisUniformLayout.writeIvec4(frameUbo, 1088, 240, 0, 0, 0);
        IrisUniformLayout.writeIvec4(frameUbo, 1104, 0, 1, 0, 2048);
        IrisUniformLayout.writeIvec4(frameUbo, 1120, 0, 70, 0, 0);
        IrisUniformLayout.writeIvec4(frameUbo, 1136, 0, 70, 0, 0);
        IrisUniformLayout.writeIvec4(frameUbo, 1152, -64, 32, -64, 0);

        IrisUniformLayout.writeMat4(drawUbo, 0, mv.get(m16));
        IrisUniformLayout.writeMat4(drawUbo, 64, proj.get(m16));
        IrisUniformLayout.writeMat4(drawUbo, 128, mvp.get(m16));
        IrisUniformLayout.writeMat4(drawUbo, 192, mvInv.get(m16));
        IrisUniformLayout.writeMat4(drawUbo, 256, projInv.get(m16));
        IrisUniformLayout.writeMat4(drawUbo, 320, ident);
        IrisUniformLayout.writeMat4(drawUbo, 384, lmMat);
        IrisUniformLayout.writeVec4(drawUbo, 448, 0f, 0f, 0f, 0f);
        IrisUniformLayout.writeVec4(drawUbo, 464, 0f, 0f, 0f, -1.0f);
        IrisUniformLayout.writeIvec4(drawUbo, 480, 8, 0, 0, 1 | (7 << 8));
        IrisUniformLayout.writeVec4(drawUbo, 496, 1f, 1f, 1f, 1f);
    }

    @Test
    void testIrisBridgeSlotAndVertexFormatClassification() {
        assertEquals(LegacyIrisRuntimePack.SLOT_TEXTURED_LIT,
                Mc263IrisBridge.mapPipelineToGbufferSlot("minecraft:pipeline/particles_particlerain_blended"));
        assertEquals(LegacyIrisRuntimePack.SLOT_WEATHER,
                Mc263IrisBridge.mapPipelineToGbufferSlot("minecraft:pipeline/weather_depth"));
        assertEquals(LegacyIrisRuntimePack.SLOT_WEATHER,
                Mc263IrisBridge.mapPipelineToGbufferSlot("minecraft:pipeline/rain"));
        assertEquals(LegacyIrisRuntimePack.SLOT_ENTITIES, Mc263IrisBridge.mapPipelineToGbufferSlot("pipeline/entity_cutout_no_cull"));
        assertEquals(LegacyIrisRuntimePack.SLOT_ENTITIES_TRANS, Mc263IrisBridge.mapPipelineToGbufferSlot("pipeline/entity_translucent"));
        assertEquals(LegacyIrisRuntimePack.SLOT_ENTITIES, Mc263IrisBridge.mapPipelineToGbufferSlot("pipeline/armor_cutout_no_cull"));
        assertEquals(LegacyIrisRuntimePack.SLOT_ENTITIES_TRANS, Mc263IrisBridge.mapPipelineToGbufferSlot("pipeline/item_entity_translucent_cull"));
        assertEquals(LegacyIrisRuntimePack.SLOT_ENTITIES, Mc263IrisBridge.mapPipelineToGbufferSlot("pipeline/entity_solid"));
        assertEquals(LegacyIrisRuntimePack.SLOT_TEXTURED_LIT, Mc263IrisBridge.mapPipelineToGbufferSlot("pipeline/text"));
        assertEquals(LegacyIrisRuntimePack.SLOT_TEXTURED_LIT, Mc263IrisBridge.mapPipelineToGbufferSlot("pipeline/text_intensity"));
        assertEquals(LegacyIrisRuntimePack.SLOT_BASIC, Mc263IrisBridge.mapPipelineToGbufferSlot("pipeline/text_background"));
        assertEquals(LegacyIrisRuntimePack.SLOT_LINE, Mc263IrisBridge.mapPipelineToGbufferSlot("pipeline/lines"));
        assertEquals(LegacyIrisRuntimePack.SLOT_HAND, Mc263IrisBridge.mapPipelineToGbufferSlot("pipeline/hand"));
        assertEquals(LegacyIrisRuntimePack.SLOT_TERRAIN_CUTOUT, Mc263IrisBridge.mapPipelineToGbufferSlot("pipeline/cutout"));
        assertEquals(LegacyIrisRuntimePack.SLOT_TERRAIN_SOLID, Mc263IrisBridge.mapPipelineToGbufferSlot("pipeline/solid"));

        // 36B ENTITY -> fmt=2, strideWords=9
        var entityVbs = new MetalityFFM.VertexBufferLayoutDesc[]{new MetalityFFM.VertexBufferLayoutDesc(0, 36, 0)};
        var entityAttrs = new MetalityFFM.VertexAttributeDesc[]{
                new MetalityFFM.VertexAttributeDesc(0, 0, 0, MetalityFFM.VTX_FLOAT3),
                new MetalityFFM.VertexAttributeDesc(1, 0, 12, MetalityFFM.VTX_UBYTE4_NORM),
                new MetalityFFM.VertexAttributeDesc(2, 0, 16, MetalityFFM.VTX_FLOAT2),
                new MetalityFFM.VertexAttributeDesc(3, 0, 24, MetalityFFM.VTX_SHORT2),
                new MetalityFFM.VertexAttributeDesc(4, 0, 28, MetalityFFM.VTX_SHORT2),
                new MetalityFFM.VertexAttributeDesc(5, 0, 32, MetalityFFM.VTX_BYTE4_NORM)
        };
        int metaEntity = Mc263IrisBridge.mapVertexFormatMeta("pipeline/entity_cutout_no_cull", entityVbs, entityAttrs, false);
        assertEquals(2, metaEntity & 0xFF);
        assertEquals(9, (metaEntity >>> 8) & 0xFF);

        // 44B ENTITY_GLINT_SPECIAL -> fmt=2, strideWords=11
        var glintVbs = new MetalityFFM.VertexBufferLayoutDesc[]{new MetalityFFM.VertexBufferLayoutDesc(0, 44, 0)};
        var glintAttrs = new MetalityFFM.VertexAttributeDesc[]{
                new MetalityFFM.VertexAttributeDesc(0, 0, 0, MetalityFFM.VTX_FLOAT3),
                new MetalityFFM.VertexAttributeDesc(1, 0, 12, MetalityFFM.VTX_UBYTE4_NORM),
                new MetalityFFM.VertexAttributeDesc(2, 0, 16, MetalityFFM.VTX_FLOAT2),
                new MetalityFFM.VertexAttributeDesc(3, 0, 24, MetalityFFM.VTX_FLOAT2),
                new MetalityFFM.VertexAttributeDesc(4, 0, 32, MetalityFFM.VTX_SHORT2),
                new MetalityFFM.VertexAttributeDesc(5, 0, 36, MetalityFFM.VTX_SHORT2),
                new MetalityFFM.VertexAttributeDesc(6, 0, 40, MetalityFFM.VTX_BYTE4_NORM)
        };
        int metaGlint = Mc263IrisBridge.mapVertexFormatMeta("pipeline/entity_glint", glintVbs, glintAttrs, false);
        assertEquals(2, metaGlint & 0xFF);
        assertEquals(11, (metaGlint >>> 8) & 0xFF);

        // 28B POSITION_TEX_LIGHTMAP_COLOR (world text) -> fmt=9, strideWords=7
        var textVbs = new MetalityFFM.VertexBufferLayoutDesc[]{new MetalityFFM.VertexBufferLayoutDesc(0, 28, 0)};
        var textAttrs = new MetalityFFM.VertexAttributeDesc[]{
                new MetalityFFM.VertexAttributeDesc(0, 0, 0, MetalityFFM.VTX_FLOAT3),
                new MetalityFFM.VertexAttributeDesc(1, 0, 12, MetalityFFM.VTX_FLOAT2),
                new MetalityFFM.VertexAttributeDesc(2, 0, 20, MetalityFFM.VTX_SHORT2),
                new MetalityFFM.VertexAttributeDesc(3, 0, 24, MetalityFFM.VTX_UBYTE4_NORM)
        };
        int metaText = Mc263IrisBridge.mapVertexFormatMeta("pipeline/text", textVbs, textAttrs, false);
        assertEquals(9, metaText & 0xFF);
        assertEquals(7, (metaText >>> 8) & 0xFF);

        // 20B POSITION_COLOR_LIGHTMAP -> fmt=12, strideWords=5
        var colLmVbs = new MetalityFFM.VertexBufferLayoutDesc[]{new MetalityFFM.VertexBufferLayoutDesc(0, 20, 0)};
        var colLmAttrs = new MetalityFFM.VertexAttributeDesc[]{
                new MetalityFFM.VertexAttributeDesc(0, 0, 0, MetalityFFM.VTX_FLOAT3),
                new MetalityFFM.VertexAttributeDesc(1, 0, 12, MetalityFFM.VTX_UBYTE4_NORM),
                new MetalityFFM.VertexAttributeDesc(2, 0, 16, MetalityFFM.VTX_SHORT2)
        };
        int metaColLm = Mc263IrisBridge.mapVertexFormatMeta("pipeline/lightning", colLmVbs, colLmAttrs, false);
        assertEquals(12, metaColLm & 0xFF);
        assertEquals(5, (metaColLm >>> 8) & 0xFF);
    }

    @Test
    void testSolasEntityTranslucentDrawsTexturedForegroundOverTerrain() throws Exception {
        Path home = Path.of(System.getProperty("user.home"));
        Path solasDir = home.resolve("Library/Application Support/PrismLauncher/instances/metality-preview/minecraft/shaderpacks/Solas-Shader-V3");
        if (!Files.exists(solasDir)) {
            solasDir = home.resolve("Library/Application Support/PrismLauncher/instances/26.3/minecraft/shaderpacks/Solas Shader V3.9.zip");
        }
        if (!Files.exists(solasDir)) {
            return;
        }

        MetalRenderPearlBackend gpuBackend = new MetalRenderPearlBackend(tempDir);
        gpuBackend.loadLibrary();
        MetalDeviceBackend backendDevice = new MetalDeviceBackend(tempDir, new GpuDebugOptions(0, false, false, false, false));
        try {
            DefaultMetalityEngine engine = backendDevice.publicEngine();
            MetalGpuDevice gpu = backendDevice.metalDevice();
            MetalityFFM ffm = gpu.ffm();

            final int w = 640;
            final int h = 360;
            var info = engine.shaders().loadPack(solasDir, w, h, 1.0f);
            assertEquals(ShaderPackFormat.LEGACY_IRIS_GLSL, info.format());
            LegacyIrisRuntimePack pack = engine.activeLegacyPack();
            assertNotNull(pack);
            assertEquals(0, pack.failedPasses(), "Solas had failed passes: " + pack.passCompileErrors());

            try (MetalGpuTexture outColor = gpu.createTexture(w, h, 1, MetalityFFM.FORMAT_RGBA16_FLOAT,
                    MetalityFFM.TEX_USAGE_RENDER_TARGET | MetalityFFM.TEX_USAGE_SAMPLED);
                 MetalGpuTexture outDepth = gpu.createTexture(w, h, 1, MetalityFFM.FORMAT_DEPTH32_FLOAT,
                    MetalityFFM.TEX_USAGE_RENDER_TARGET | MetalityFFM.TEX_USAGE_SAMPLED);
                 MetalGpuTexture terrainTex = createSolidTestTexture(gpu, (byte) 40, (byte) 150, (byte) 45, (byte) 255);
                 MetalGpuTexture entityTex = createHalfRedHalfTransparentEntityTex(gpu);
                 MetalGpuTexture lmTex = createSolidTestTexture(gpu, (byte) 240, (byte) 240, (byte) 240, (byte) 255);
                 MetalGpuBuffer terrVb = createPaddedTestTerrainQuadBuffer(gpu);
                 MetalGpuBuffer entVb = createEntity36BQuadBuffer(gpu);
                 MetalGpuBuffer idxBuf = createQuadIndexBuffer(gpu);
                 MetalGpuBuffer readback = gpu.createBuffer((long) w * h * 8L, false);
                 Arena arena = Arena.ofConfined()) {

                long nearestSamp = gpu.getOrCreateSamplerEx(false, false, false, false, 1, 0.0f);
                MemorySegment frameUbo = arena.allocate(2192L, 16L);
                MemorySegment terrDrawUbo = arena.allocate(512L, 16L);
                MemorySegment entDrawUbo = arena.allocate(512L, 16L);
                populateTestUniforms(frameUbo, terrDrawUbo, w, h);
                MemorySegment.copy(terrDrawUbo, 0L, entDrawUbo, 0L, 512L);
                IrisUniformLayout.writeVec4(entDrawUbo, 464, 0f, 0f, 0f, 0.01f);
                IrisUniformLayout.writeIvec4(entDrawUbo, 480, 11, 0, 0, 2 | (9 << 8));

                for (int f = 0; f < 2; ++f) {
                    gpu.beginFrame();
                    pack.frameBegin(MemorySegment.NULL, w, h, frameUbo);
                    pack.gbufferBeginDraw(
                            LegacyIrisRuntimePack.SLOT_TERRAIN_SOLID,
                            MetalityFFM.DEPTH_GREATER, true, MetalityFFM.CULL_NONE,
                            true, MetalityFFM.BLEND_OPAQUE, terrDrawUbo,
                            terrVb.handle(), 0L, 0L, 0L,
                            terrainTex.handle(), nearestSamp, lmTex.handle(), nearestSamp, 0L
                    );
                    ffm.cmdDrawIndexedInstanced(gpu.nativeContext(), idxBuf.handle(), 0L, 6, false, 1, 0, 0);
                    pack.gbufferBeginDraw(
                            LegacyIrisRuntimePack.SLOT_ENTITIES_TRANS,
                            MetalityFFM.DEPTH_GREATER, true, MetalityFFM.CULL_NONE,
                            false, MetalityFFM.BLEND_ALPHA, entDrawUbo,
                            entVb.handle(), 0L, 0L, 0L,
                            entityTex.handle(), nearestSamp, lmTex.handle(), nearestSamp, 0L
                    );
                    ffm.cmdDrawIndexedInstanced(gpu.nativeContext(), idxBuf.handle(), 0L, 6, false, 1, 0, 0);
                    ffm.cmdEndRenderPass(gpu.nativeContext());
                    pack.executeDeferred();
                    pack.executeCompositeAndFinal(outColor.handle(), outDepth.handle());
                    if (f == 1) {
                        ffm.cmdCopyTextureToBuffer(gpu.nativeContext(), outColor.handle(), readback.handle(), 0L, w * 8, w, h);
                    }
                    long fid = gpu.endFrame(false);
                    assertTrue(gpu.waitFrameComplete(fid, 5000L));
                }

                MemorySegment seg = readback.cpuSegment();
                int nanCount = 0;
                double leftR = 0.0, leftG = 0.0, leftB = 0.0;
                double rightR = 0.0, rightG = 0.0, rightB = 0.0;
                int leftN = 0, rightN = 0;
                for (int y = h * 3 / 8; y < h * 5 / 8; y += 4) {
                    for (int x = w / 4; x < (w * 7) / 16; x += 4) {
                        long off = ((long) y * w + x) * 8L;
                        float r = Float.float16ToFloat(seg.get(ValueLayout.JAVA_SHORT, off));
                        float g = Float.float16ToFloat(seg.get(ValueLayout.JAVA_SHORT, off + 2L));
                        float b = Float.float16ToFloat(seg.get(ValueLayout.JAVA_SHORT, off + 4L));
                        if (!Float.isFinite(r) || !Float.isFinite(g) || !Float.isFinite(b)) { ++nanCount; continue; }
                        leftR += r; leftG += g; leftB += b; ++leftN;
                    }
                    for (int x = (w * 9) / 16; x < (w * 3) / 4; x += 4) {
                        long off = ((long) y * w + x) * 8L;
                        float r = Float.float16ToFloat(seg.get(ValueLayout.JAVA_SHORT, off));
                        float g = Float.float16ToFloat(seg.get(ValueLayout.JAVA_SHORT, off + 2L));
                        float b = Float.float16ToFloat(seg.get(ValueLayout.JAVA_SHORT, off + 4L));
                        if (!Float.isFinite(r) || !Float.isFinite(g) || !Float.isFinite(b)) { ++nanCount; continue; }
                        rightR += r; rightG += g; rightB += b; ++rightN;
                    }
                }
                leftR /= leftN; leftG /= leftN; leftB /= leftN;
                rightR /= rightN; rightG /= rightN; rightB /= rightN;
                System.out.printf("[SolasEntityTest] leftRed=(%.4f,%.4f,%.4f) rightTransparentBg=(%.4f,%.4f,%.4f)%n",
                        leftR, leftG, leftB, rightR, rightG, rightB);
                assertEquals(0, nanCount, "Solas entity test produced NaNs");
                assertTrue(leftR > leftB + 0.02 && leftR > rightR + 0.02,
                        "Expected opaque red Solas entity quad on left half over terrain/sky background");
            }
        } finally {
            backendDevice.close();
        }
    }

    /** Iris samples the block atlas with nearest texels but blends between mip levels. */
    @Test
    void defaultAtlasSamplerBlendsMipLevels() throws Exception {
        var shaders = Files.createDirectories(tempDir.resolve("mips/shaders"));
        Files.writeString(shaders.resolve("gbuffers_entities.vsh"),
                "varying vec2 uv;\nvoid main() { gl_Position = ftransform(); uv = gl_MultiTexCoord0.xy; }");
        Files.writeString(shaders.resolve("gbuffers_entities.fsh"),
                "uniform sampler2D texture;\nvarying vec2 uv;\n"
                        + "void main() { gl_FragData[0] = vec4(texture2DLod(texture, uv, 0.5).rgb, 1.0); }");
        Files.writeString(shaders.resolve("final.fsh"),
                "uniform sampler2D colortex0;\nuniform float viewWidth;\nuniform float viewHeight;\n"
                        + "void main() { gl_FragColor = texture2D(colortex0, gl_FragCoord.xy / vec2(viewWidth, viewHeight)); }");
        new MetalRenderPearlBackend(tempDir).loadLibrary();
        var device = new MetalDeviceBackend(tempDir, new GpuDebugOptions(0, false, false, false, false));
        try {
            final int w = 64, h = 64;
            var gpu = device.metalDevice();
            var ffm = gpu.ffm();
            device.publicEngine().shaders().loadPack(tempDir.resolve("mips"), w, h, 1.0f);
            var pack = device.publicEngine().activeLegacyPack();
            assertNotNull(pack);
            assertEquals(0, pack.failedPasses(), pack.passCompileErrors().toString());
            int usage = MetalityFFM.TEX_USAGE_RENDER_TARGET | MetalityFFM.TEX_USAGE_SAMPLED;
            try (var color = gpu.createTexture(w, h, 1, MetalityFFM.FORMAT_RGBA16_FLOAT, usage);
                 var depth = gpu.createTexture(w, h, 1, MetalityFFM.FORMAT_DEPTH32_FLOAT, usage);
                 var atlas = gpu.createTexture(16, 16, 2, MetalityFFM.FORMAT_RGBA8_UNORM, MetalityFFM.TEX_USAGE_SAMPLED);
                 var light = createSolidTestTexture(gpu, (byte) 255, (byte) 255, (byte) 255, (byte) 255);
                 var quad = createEntity36BQuadBuffer(gpu);
                 var indices = createQuadIndexBuffer(gpu);
                 var readback = gpu.createBuffer((long) w * h * 8L, false);
                 var arena = Arena.ofConfined()) {
                for (int mip = 0; mip < 2; mip++) {
                    int size = 16 >> mip;
                    var pixels = ByteBuffer.allocateDirect(size * size * 4);
                    while (pixels.hasRemaining()) pixels.put((byte) (mip == 0 ? 255 : 0));
                    gpu.commandEncoder().writeToTexture(atlas, mip, 0, 0, size, size, pixels.flip(), size * 4);
                }
                var frame = arena.allocate(2192L, 16L);
                var draw = arena.allocate(512L, 16L);
                populateTestUniforms(frame, draw, w, h);
                IrisUniformLayout.writeVec4(draw, 464, 0f, 0f, 0f, -1f);
                IrisUniformLayout.writeIvec4(draw, 480, 11, 0, 0, 2 | (9 << 8));
                gpu.beginFrame();
                pack.frameBegin(MemorySegment.NULL, w, h, frame);
                assertTrue(pack.gbufferBeginDraw(LegacyIrisRuntimePack.SLOT_ENTITIES,
                        MetalityFFM.DEPTH_GREATER, true, MetalityFFM.CULL_NONE, false, MetalityFFM.BLEND_OPAQUE, draw,
                        quad.handle(), 0L, 0L, 0L, atlas.handle(), 0L, light.handle(), 0L, 0L));
                ffm.cmdDrawIndexedInstanced(gpu.nativeContext(), indices.handle(), 0L, 6, false, 1, 0, 0);
                ffm.cmdEndRenderPass(gpu.nativeContext());
                pack.executeDeferred();
                pack.executeCompositeAndFinal(color.handle(), depth.handle());
                ffm.cmdCopyTextureToBuffer(gpu.nativeContext(), color.handle(), readback.handle(), 0L, w * 8, w, h);
                assertTrue(gpu.waitFrameComplete(gpu.endFrame(false), 5000L));
                float red = Float.float16ToFloat(readback.cpuSegment()
                        .get(ValueLayout.JAVA_SHORT, ((h * 5L / 8) * w + w / 2) * 8L));
                assertEquals(0.5f, red, 0.02f, "level 0 is white and level 1 is black");
            }
        } finally {
            device.close();
        }
    }

    /**
     * A Distant Horizons LOD quad, packed as DH 3.5 packs it for Iris, drawn through dh_terrain into the gbuffers
     * and DH depth. The final pass reads it back the way Unbound does: colour and material from the gbuffers,
     * distance from dhDepthTex through dhProjectionInverse, and dhDepthTex1 after the opaque snapshot.
     */
    @Test
    void distantHorizonsTerrainDrawsThroughDhTerrainAndItsOwnDepth() throws Exception {
        float[] drawn = renderDistantHorizonsQuad("dh", false, null);
        assertEquals(200f / 255f, drawn[0], 0.01f, "vertex colour, and dhDepthTex1 equals dhDepthTex after the snapshot");
        assertEquals(13f / 16f, drawn[1], 0.01f, "dhMaterialId is DH_BLOCK_GRASS");
        assertEquals(12.5f / 16f, drawn[2], 0.01f, "block light 12 reaches the lightmap coordinate as on Iris");
        assertEquals(0.5f, drawn[3], 0.01f, "the LOD is 500 blocks away by dhDepthTex and dhProjectionInverse");

        // A failed DH pass clears DH depth; the composites then see no far terrain at all.
        float[] cleared = renderDistantHorizonsQuad("dh-cleared", true, null);
        assertTrue(cleared[3] > 1.9f, "cleared DH depth reads as the DH far plane, got " + cleared[3]);
    }

    /**
     * Unbound multiplies the LOD colour by the quad's tile, where 128 means unchanged. The quad uses tile 2 of a
     * two-row atlas, so a wrong cell, row or face axis reads another colour.
     */
    @Test
    void distantHorizonsTerrainUsesItsBlockTexture() throws Exception {
        float[] plain = renderDistantHorizonsQuad("dh-untextured", false, null, 0);
        assertEquals(200f / 255f, plain[0], 0.01f, "tile 0 means no texture");
        float[] textured = renderDistantHorizonsQuad("dh-textured", false, null, 258);
        assertEquals(200f / 255f * (64f / 255f * 2f), textured[0], 0.01f, "vertex colour times twice the tile's red");
    }

    /** With improved fog on, Minecraft paints the sky after solid terrain and knows nothing of DH depth. */
    @Test
    void lateSkyDoesNotCoverDistantHorizonsTerrain() throws Exception {
        float[] drawn = renderDistantHorizonsQuad("dh-sky", false, new FarTerrainOrder());
        assertEquals(200f / 255f, drawn[0], 0.01f, "far terrain keeps its own colour, not the sky's");
    }

    @Test
    void aPackWithoutDhTerrainRefusesDistantHorizonsDraws() throws Exception {
        var shaders = Files.createDirectories(tempDir.resolve("nodh/shaders"));
        Files.writeString(shaders.resolve("gbuffers_basic.vsh"), "void main() { gl_Position = ftransform(); }");
        Files.writeString(shaders.resolve("gbuffers_basic.fsh"), "void main() { gl_FragColor = vec4(1.0); }");
        Files.writeString(shaders.resolve("final.fsh"), "void main() { gl_FragColor = vec4(1.0); }");
        dev.metality.shader.legacy.DistantHorizonsSupport.setActive(true);
        new MetalRenderPearlBackend(tempDir).loadLibrary();
        var device = new MetalDeviceBackend(tempDir, new GpuDebugOptions(0, false, false, false, false));
        try (var arena = Arena.ofConfined()) {
            var gpu = device.metalDevice();
            device.publicEngine().shaders().loadPack(tempDir.resolve("nodh"), 32, 32, 1.0f);
            var pack = device.publicEngine().activeLegacyPack();
            assertNotNull(pack);
            assertFalse(pack.hasDhTerrain());
            var frame = arena.allocate(2192L, 16L);
            var draw = arena.allocate(512L, 16L);
            populateTestUniforms(frame, draw, 32, 32);
            gpu.beginFrame();
            pack.frameBegin(MemorySegment.NULL, 32, 32, frame);
            assertFalse(pack.gbufferBeginDraw(LegacyIrisRuntimePack.SLOT_DH_TERRAIN, MetalityFFM.DEPTH_GREATER, true,
                    MetalityFFM.CULL_NONE, false, MetalityFFM.BLEND_OPAQUE, draw, 0L, 0L, 0L, 0L, 0L, 0L, 0L, 0L, 0L),
                    "no dh_terrain means no DH draw, never a fallback program");
            assertTrue(gpu.waitFrameComplete(gpu.endFrame(false), 5000L));
        } finally {
            dev.metality.shader.legacy.DistantHorizonsSupport.setActive(false);
            device.close();
        }
    }

    /** Returns final's centre pixel: (colour red gated on dhDepthTex1, material / 16, light x, view distance / 1000). */
    private float[] renderDistantHorizonsQuad(String name, boolean clearAfterDraw, FarTerrainOrder lateSky) throws Exception {
        return renderDistantHorizonsQuad(name, clearAfterDraw, lateSky, 0);
    }

    private float[] renderDistantHorizonsQuad(String name, boolean clearAfterDraw, FarTerrainOrder lateSky,
                                              int tile) throws Exception {
        var shaders = Files.createDirectories(tempDir.resolve(name + "/shaders"));
        Files.writeString(shaders.resolve("gbuffers_basic.vsh"), "void main() { gl_Position = ftransform(); }");
        Files.writeString(shaders.resolve("gbuffers_basic.fsh"), "void main() { gl_FragColor = vec4(1.0); }");
        Files.writeString(shaders.resolve("gbuffers_skybasic.vsh"), "void main() { gl_Position = ftransform(); }");
        Files.writeString(shaders.resolve("gbuffers_skybasic.fsh"),
                "void main() { gl_FragData[0] = vec4(0.0, 0.0, 1.0, 1.0); }");
        Files.writeString(shaders.resolve("dh_terrain.vsh"), """
                uniform mat4 dhProjection;
                uniform mat4 gbufferModelView;
                flat out int mat;
                out vec2 lm;
                out vec4 col;
                void main() {
                    mat = dhMaterialId;
                    lm = (gl_TextureMatrix[1] * gl_MultiTexCoord1).xy;
                    col = gl_Color;
                    gl_Position = dhProjection * gbufferModelView * gl_Vertex;
                }
                """);
        Files.writeString(shaders.resolve("dh_terrain.fsh"), """
                flat in int mat;
                in vec2 lm;
                in vec4 col;
                void main() {
                    /* DRAWBUFFERS:01 */
                    vec3 rgb = col.rgb;
                    #ifdef DISTANT_HORIZONS_TEXTURES
                        if (dh_hasTexture()) {
                            vec4 texel = dh_sampleTexture();
                            rgb = mix(rgb, clamp(rgb * (texel.rgb * 2.0), 0.0, 1.0), texel.a);
                        }
                    #endif
                    gl_FragData[0] = vec4(rgb, 1.0);
                    gl_FragData[1] = vec4(float(mat) / 16.0, lm, 1.0);
                }
                """);
        Files.writeString(shaders.resolve("final.fsh"), """
                uniform sampler2D colortex0;
                uniform sampler2D colortex1;
                uniform sampler2D dhDepthTex;
                uniform sampler2D dhDepthTex1;
                uniform mat4 dhProjectionInverse;
                uniform float viewWidth;
                uniform float viewHeight;
                void main() {
                    vec2 uv = gl_FragCoord.xy / vec2(viewWidth, viewHeight);
                    float d = texture2D(dhDepthTex, uv).r;
                    float d1 = texture2D(dhDepthTex1, uv).r;
                    vec4 view = dhProjectionInverse * vec4(uv * 2.0 - 1.0, d * 2.0 - 1.0, 1.0);
                    float red = abs(d - d1) < 1e-5 ? texture2D(colortex0, uv).r : 0.0;
                    vec4 data = texture2D(colortex1, uv);
                    gl_FragColor = vec4(red, data.r, data.g, (-view.z / view.w) / 1000.0);
                }
                """);
        dev.metality.shader.legacy.DistantHorizonsSupport.setActive(true);
        new MetalRenderPearlBackend(tempDir).loadLibrary();
        var device = new MetalDeviceBackend(tempDir, new GpuDebugOptions(0, false, false, false, false));
        try {
            final int w = 64, h = 64;
            var gpu = device.metalDevice();
            var ffm = gpu.ffm();
            device.publicEngine().shaders().loadPack(tempDir.resolve(name), w, h, 1.0f);
            var pack = device.publicEngine().activeLegacyPack();
            assertNotNull(pack);
            assertEquals(0, pack.failedPasses(), pack.passCompileErrors().toString());
            assertTrue(pack.hasDhTerrain(), "dh_terrain compiled and DH depth is on");
            int usage = MetalityFFM.TEX_USAGE_RENDER_TARGET | MetalityFFM.TEX_USAGE_SAMPLED;
            try (var color = gpu.createTexture(w, h, 1, MetalityFFM.FORMAT_RGBA16_FLOAT, usage);
                 var depth = gpu.createTexture(w, h, 1, MetalityFFM.FORMAT_DEPTH32_FLOAT, usage);
                 var quad = createDistantHorizonsQuad(gpu, tile);
                 var atlas = gpu.createTexture(4096, 32, 5, MetalityFFM.FORMAT_RGBA8_UNORM, MetalityFFM.TEX_USAGE_SAMPLED);
                 var indices = createQuadIndexBuffer(gpu);
                 var readback = gpu.createBuffer((long) w * h * 8L, false);
                 var arena = Arena.ofConfined()) {
                var frame = arena.allocate(2192L, 16L);
                var draw = arena.allocate(512L, 16L);
                populateTestUniforms(frame, draw, w, h);
                for (int mip = 0; mip < 5; mip++) {
                    var white = ByteBuffer.allocateDirect((4096 >> mip) * (32 >> mip) * 4);
                    while (white.hasRemaining()) white.put((byte) 255);
                    gpu.commandEncoder().writeToTexture(atlas, mip, 0, 0, 4096 >> mip, 32 >> mip, white.flip(), (4096 >> mip) * 4);
                }
                // Camera looking down -Z; DH planes as Iris computes them for a 1,000 block LOD distance.
                float[] m16 = new float[16];
                Matrix4f identity = new Matrix4f();
                IrisUniformLayout.writeMat4(frame, 0, identity.get(m16));
                IrisUniformLayout.writeMat4(frame, 64, identity.get(m16));
                float near = 16f, far = 2000f;
                IrisUniformLayout.writeVec4(frame, IrisUniformLayout.OFF_DH_PLANES, near, far, 1024f, near);
                IrisUniformLayout.writeVec4(frame, IrisUniformLayout.OFF_DH_PREVIOUS_FAR, far, 0f, 0f, 0f);
                Matrix4f dhProj = new Matrix4f().perspective((float) Math.toRadians(70.0), (float) w / h, near, far);
                IrisUniformLayout.writeMat4(draw, 0, identity.get(m16));
                IrisUniformLayout.writeMat4(draw, 64, dhProj.get(m16));
                IrisUniformLayout.writeMat4(draw, 128, dhProj.get(m16));
                // modelOffset: the LOD corner relative to the camera.
                IrisUniformLayout.writeVec4(draw, 464, -1000f, -1000f, -500f, -1f);
                IrisUniformLayout.writeIvec4(draw, 480, 8, 0, 0, Mc263IrisBridge.DH_VERTEX_FORMAT);
                gpu.beginFrame();
                pack.frameBegin(MemorySegment.NULL, w, h, frame);
                Runnable farTerrain = () -> {
                    // DH uploads a new tile here, after the frame and maybe the world pass have begun.
                    var pixels = ByteBuffer.allocateDirect(16 * 16 * 4);
                    while (pixels.hasRemaining()) pixels.put((byte) 64).put((byte) 128).put((byte) 128).put((byte) 255);
                    dev.metality.mc263.dh.FarTerrainAtlas.upload(atlas, pixels.flip(), 2 * 16, 16);
                    assertTrue(pack.gbufferBeginDraw(LegacyIrisRuntimePack.SLOT_DH_TERRAIN, MetalityFFM.DEPTH_GREATER, true,
                            MetalityFFM.CULL_NONE, false, MetalityFFM.BLEND_OPAQUE, draw,
                            quad.handle(), 0L, 0L, 0L, atlas.handle(), 0L, 0L, 0L, 0L));
                    pack.drawIndexed(indices.handle(), 0L, 6, false);
                    pack.dhSnapshotOpaque();
                };
                if (lateSky == null) {
                    farTerrain.run();
                } else {
                    // As Mc263IrisBridge draws minecraft:pipeline/blit_sky.
                    var skyDraw = arena.allocate(512L, 16L);
                    MemorySegment.copy(draw, 0L, skyDraw, 0L, 512L);
                    IrisUniformLayout.writeIvec4(skyDraw, 480, 1, 0, 0, 14);
                    Runnable sky = () -> {
                        assertTrue(pack.gbufferBeginDraw(LegacyIrisRuntimePack.SLOT_SKYBASIC, MetalityFFM.DEPTH_EQUAL, false,
                                MetalityFFM.CULL_NONE, true, MetalityFFM.BLEND_OPAQUE, skyDraw,
                                0L, 0L, 0L, 0L, 0L, 0L, 0L, 0L, 0L));
                        ffm.cmdDraw(gpu.nativeContext(), 0, 3);
                    };
                    lateSky.draw(true, sky, farTerrain);
                    if (!lateSky.skipLateSky()) sky.run();
                }
                if (clearAfterDraw) pack.dhClearDepth();
                pack.executeDeferred();
                pack.executeCompositeAndFinal(color.handle(), depth.handle());
                ffm.cmdCopyTextureToBuffer(gpu.nativeContext(), color.handle(), readback.handle(), 0L, w * 8, w, h);
                assertTrue(gpu.waitFrameComplete(gpu.endFrame(false), 5000L));
                long base = ((h / 2L) * w + w / 2) * 8L;
                float[] out = new float[4];
                for (int c = 0; c < 4; ++c) {
                    out[c] = Float.float16ToFloat(readback.cpuSegment().get(ValueLayout.JAVA_SHORT, base + 2L * c));
                }
                return out;
            }
        } finally {
            dev.metality.shader.legacy.DistantHorizonsSupport.setActive(false);
            device.close();
        }
    }

    /**
     * Four DH 3.5 vertices in POS_META_COLOR_MATERIAL_NORMAL_TEXTURE_OFFSET: 16-bit x, y, z and meta
     * (light 0xC3 = block 12, sky 3), RGBA8 colour, then material 13 (grass), normal index 1 and the texture tile, zero offsets.
     */
    private static MetalGpuBuffer createDistantHorizonsQuad(MetalGpuDevice gpu, int tile) {
        MetalGpuBuffer buf = gpu.createBuffer(4L * 24L, true);
        ByteBuffer bb = ByteBuffer.allocateDirect(4 * 24).order(ByteOrder.LITTLE_ENDIAN);
        int[][] pos = {{400, 400}, {400, 1600}, {1600, 1600}, {1600, 400}};
        for (int[] p : pos) {
            bb.putShort((short) p[0]).putShort((short) p[1]).putShort((short) 0).putShort((short) 0x00C3);
            bb.put((byte) 200).put((byte) 100).put((byte) 50).put((byte) 255);
            bb.put((byte) 13).put((byte) 1).put((byte) tile).put((byte) (tile >> 8));
            bb.putInt(0);
            bb.putInt(0);
        }
        bb.flip();
        buf.writeBytes(bb, 0L);
        return buf;
    }

    /**
     * Only a tinted surface may stand in for water when a block's number is unknown. Glass has no tint.
     * New numbers must not reach a frame that is already being drawn.
     */
    @Test
    void glassIsNeverDrawnAsWater() throws Exception {
        var shaders = Files.createDirectories(tempDir.resolve("glass/shaders"));
        Files.writeString(shaders.resolve("block.properties"), "block.32000=water\nblock.32008=glass\n");
        Files.writeString(shaders.resolve("gbuffers_water.vsh"),
                "attribute vec4 mc_Entity;\nvarying float id;\nvoid main() { gl_Position = ftransform(); id = mc_Entity.x; }");
        Files.writeString(shaders.resolve("gbuffers_water.fsh"),
                "varying float id;\nvoid main() { gl_FragData[0] = vec4(abs(id - 32000.0) < 0.5 ? 1.0 : abs(id - 32008.0) < 0.5 ? 0.5 : 0.25,"
                        + " 0.0, 0.0, 1.0); }");
        Files.writeString(shaders.resolve("final.fsh"),
                "uniform sampler2D colortex0;\nuniform float viewWidth;\nuniform float viewHeight;\n"
                        + "void main() { gl_FragColor = texture2D(colortex0, gl_FragCoord.xy / vec2(viewWidth, viewHeight)); }");
        new MetalRenderPearlBackend(tempDir).loadLibrary();
        var device = new MetalDeviceBackend(tempDir, new GpuDebugOptions(0, false, false, false, false));
        try {
            device.publicEngine().shaders().loadPack(tempDir.resolve("glass"), 64, 64, 1.0f);
            var pack = device.publicEngine().activeLegacyPack();
            assertNotNull(pack);
            assertEquals(0, pack.failedPasses(), pack.passCompileErrors().toString());
            assertEquals(32000, pack.waterBlockId());
            assertEquals(1.0f, translucentTerrainRed(device, pack, 0xffe4763f, null, null), 0.02f, "blue water without a number is water");
            assertEquals(0.25f, translucentTerrainRed(device, pack, 0xffffffff, null, null), 0.02f, "clear or stained glass is not water");
            assertEquals(0.25f, translucentTerrainRed(device, pack, 0xffcccccc, null, null), 0.02f, "shaded glass is not water");
            var glass = new short[256 * 128 * 256];
            var water = new short[glass.length];
            java.util.Arrays.fill(glass, (short) 32008);
            java.util.Arrays.fill(water, (short) 32000);
            for (int i = 0; i < 4; i++) {
                assertEquals(0.5f, translucentTerrainRed(device, pack, 0xffffffff, glass, water), 0.02f,
                        "a frame keeps the numbers it started with");
                assertEquals(1.0f, translucentTerrainRed(device, pack, 0xffffffff, water, glass), 0.02f,
                        "the next frame has the newest numbers");
            }
            var wetGlass = new short[glass.length];
            java.util.Arrays.fill(wetGlass, (short) (32008 | 0x8000));
            assertEquals(1.0f, translucentTerrainRed(device, pack, 0xffe4763f, wetGlass, null), 0.02f,
                    "water inside another block is water");
            assertEquals(0.5f, translucentTerrainRed(device, pack, 0xffe4763f, glass, null), 0.02f,
                    "a tinted block without water keeps its own number");
            // A lead is a strip: with single triangles the lower right half is missing.
            float[] strip = terrainQuadRed(device, pack, 0xffffffff, null, null, true);
            float[] single = terrainQuadRed(device, pack, 0xffffffff, null, null, false);
            assertTrue(strip[1] > 0.2f && strip[2] > 0.2f, "a strip is whole: " + strip[1] + " " + strip[2]);
            assertTrue(single[1] > 0.2f && single[2] < 0.05f, "the next draw is single triangles again: " + single[1] + " " + single[2]);
        } finally {
            device.close();
        }
    }

    /** Draws one translucent terrain quad with an ABGR vertex colour and returns the red in its middle. */
    private static float translucentTerrainRed(MetalDeviceBackend device, LegacyIrisRuntimePack pack, int colour,
                                               short[] numbers, short[] nextNumbers) {
        return terrainQuadRed(device, pack, colour, numbers, nextNumbers, null)[0];
    }

    /**
     * Red in the middle, the upper left and the lower right of one quad. {@code stripOf} is null for an indexed quad,
     * else four plain vertices, drawn as a strip when true.
     */
    private static float[] terrainQuadRed(MetalDeviceBackend device, LegacyIrisRuntimePack pack, int colour,
                                          short[] numbers, short[] nextNumbers, Boolean stripOf) {
        final int w = 64, h = 64;
        var gpu = device.metalDevice();
        var ffm = gpu.ffm();
        int usage = MetalityFFM.TEX_USAGE_RENDER_TARGET | MetalityFFM.TEX_USAGE_SAMPLED;
        try (var color = gpu.createTexture(w, h, 1, MetalityFFM.FORMAT_RGBA16_FLOAT, usage);
             var depth = gpu.createTexture(w, h, 1, MetalityFFM.FORMAT_DEPTH32_FLOAT, usage);
             var white = createSolidTestTexture(gpu, (byte) 255, (byte) 255, (byte) 255, (byte) 255);
             var quad = gpu.createBuffer(4L * 28L, true);
             var indices = createQuadIndexBuffer(gpu);
             var readback = gpu.createBuffer((long) w * h * 8L, false);
             var arena = Arena.ofConfined()) {
            var bytes = ByteBuffer.allocateDirect(4 * 28).order(ByteOrder.nativeOrder());
            float[] left = {-4f, -3.5f, -5f, 0f, 1f}, top = {-4f, 0.5f, -5f, 0f, 0f};
            float[] far = {4f, 0.5f, -5f, 1f, 0f}, right = {4f, -3.5f, -5f, 1f, 1f};
            float[][] corners = stripOf == null ? new float[][] {left, top, far, right} : new float[][] {left, right, top, far};
            for (float[] c : corners) {
                bytes.putFloat(c[0]).putFloat(c[1]).putFloat(c[2]).putInt(colour).putFloat(c[3]).putFloat(c[4]);
                bytes.putShort((short) 240).putShort((short) 240);
            }
            quad.writeBytes(bytes.flip(), 0L);
            var frame = arena.allocate(2192L, 16L);
            var draw = arena.allocate(512L, 16L);
            populateTestUniforms(frame, draw, w, h);
            IrisUniformLayout.writeVec4(frame, 1040, 0f, pack.waterBlockId(), 1024f, 512f);
            IrisUniformLayout.writeIvec4(draw, 480, 17, 0, 0, 1 | (7 << 8));
            gpu.beginFrame();
            if (numbers != null) {
                IrisUniformLayout.writeIvec4(frame, 1152, -64, 32, -64, 1);
                pack.uploadBlockIdGrid(-64, 32, -64, numbers);
            }
            pack.frameBegin(MemorySegment.NULL, w, h, frame);
            assertTrue(pack.gbufferBeginDraw(LegacyIrisRuntimePack.SLOT_WATER,
                    MetalityFFM.DEPTH_GREATER, true, MetalityFFM.CULL_NONE, false, MetalityFFM.BLEND_OPAQUE, draw,
                    quad.handle(), 0L, 0L, 0L, white.handle(), 0L, white.handle(), 0L, 0L));
            if (stripOf == null) {
                ffm.cmdDrawIndexedInstanced(gpu.nativeContext(), indices.handle(), 0L, 6, false, 1, 0, 0);
            } else {
                if (stripOf) ffm.cmdSetTopology(gpu.nativeContext(), MetalityFFM.TOPOLOGY_TRIANGLE_STRIP);
                ffm.cmdDraw(gpu.nativeContext(), 0, 4);
            }
            if (nextNumbers != null) pack.uploadBlockIdGrid(-64, 32, -64, nextNumbers);
            ffm.cmdEndRenderPass(gpu.nativeContext());
            pack.executeDeferred();
            pack.executeCompositeAndFinal(color.handle(), depth.handle());
            ffm.cmdCopyTextureToBuffer(gpu.nativeContext(), color.handle(), readback.handle(), 0L, w * 8, w, h);
            assertTrue(gpu.waitFrameComplete(gpu.endFrame(false), 5000L));
            float[] red = new float[3];
            int[][] at = {{w / 2, h * 5 / 8}, {w / 4, h * 3 / 8}, {w * 3 / 4, h * 11 / 16}};
            for (int i = 0; i < 3; i++) {
                red[i] = Float.float16ToFloat(readback.cpuSegment().get(ValueLayout.JAVA_SHORT, ((long) at[i][1] * w + at[i][0]) * 8L));
            }
            return red;
        }
    }

    private static MetalGpuTexture createHalfRedHalfTransparentEntityTex(MetalGpuDevice gpu) {
        MetalGpuTexture tex = gpu.createTexture(16, 16, 1, MetalityFFM.FORMAT_RGBA8_UNORM, MetalityFFM.TEX_USAGE_SAMPLED);
        ByteBuffer px = ByteBuffer.allocateDirect(16 * 16 * 4);
        for (int y = 0; y < 16; ++y) {
            for (int x = 0; x < 16; ++x) {
                if (x < 8) {
                    px.put((byte) 245).put((byte) 25).put((byte) 25).put((byte) 255);
                } else {
                    px.put((byte) 0).put((byte) 0).put((byte) 0).put((byte) 0);
                }
            }
        }
        px.flip();
        gpu.commandEncoder().writeToTexture(tex, 0, 0, 0, 16, 16, px, 16 * 4);
        return tex;
    }

    private static MetalGpuBuffer createEntity36BQuadBuffer(MetalGpuDevice gpu) {
        MetalGpuBuffer buf = gpu.createBuffer(4L * 36L, true);
        ByteBuffer bb = ByteBuffer.allocateDirect(4 * 36).order(ByteOrder.nativeOrder());
        float[][] pos = {
                {-4f, -3.5f, -5f},
                {-4f,  0.5f, -5f},
                { 4f,  0.5f, -5f},
                { 4f, -3.5f, -5f}
        };
        float[][] uvs = {{0f, 1f}, {0f, 0f}, {1f, 0f}, {1f, 1f}};
        for (int i = 0; i < 4; ++i) {
            bb.putFloat(pos[i][0]).putFloat(pos[i][1]).putFloat(pos[i][2]);
            bb.put((byte) 255).put((byte) 255).put((byte) 255).put((byte) 255);
            bb.putFloat(uvs[i][0]).putFloat(uvs[i][1]);
            bb.putShort((short) 0).putShort((short) 10);
            bb.putShort((short) 240).putShort((short) 240);
            bb.put((byte) 0).put((byte) 0).put((byte) 127).put((byte) 0);
        }
        bb.flip();
        buf.writeBytes(bb, 0L);
        return buf;
    }
}
