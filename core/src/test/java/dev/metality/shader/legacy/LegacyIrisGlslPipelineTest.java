package dev.metality.shader.legacy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.metality.shader.legacy.LegacyGlslPreprocessor.PassKind;
import dev.metality.shader.legacy.LegacyGlslPreprocessor.PreprocessResult;
import dev.metality.shader.legacy.LegacyGlslPreprocessor.SamplerBindingSpec;
import dev.metality.shader.legacy.LegacyGlslPreprocessor.VaryingLocationTable;
import dev.metality.spi.GlslSpirvTranspilerSpi.ShaderStage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

public final class LegacyIrisGlslPipelineTest {

    @TempDir
    Path tempDir;

    @Test
    void usesIris2641BiomeOrderForBothCameraAndPackExpressions() {
        assertEquals(1, IrisBiomeIds.id("plains"));
        assertEquals(48, IrisBiomeIds.id("cold_ocean"));
        assertEquals(58, IrisBiomeIds.id("nether_wastes"));
        assertEquals(63, IrisBiomeIds.id("the_end"));
        assertEquals(67, IrisBiomeIds.id("end_barrens"));
        assertEquals(-1, IrisBiomeIds.id("not_registered"));
        assertEquals(58, IrisBiomeIds.constant("BIOME_NETHER_WASTES"));
        assertEquals(63, IrisBiomeIds.constant("BIOME_THE_END"));
        assertEquals(11, IrisBiomeIds.constant("CAT_OCEAN"));
        assertEquals(16, IrisBiomeIds.constant("CAT_NETHER"));
        assertEquals(8, IrisBiomeIds.constant("CAT_THE_END"));
    }

    @Test
    void aliasesNeedIndependentMetalSlotsForTheSameTexture() throws Exception {
        Files.createDirectories(tempDir.resolve("shaders"));
        try (var archive = ShaderPackArchive.open(tempDir)) {
            var source = """
                    uniform sampler2D gaux2;
                    uniform sampler2D colortex5;
                    void main() {
                        gl_FragColor = texture2D(gaux2, vec2(0.0)) + texture2D(colortex5, vec2(1.0));
                    }
                    """;
            var result = LegacyGlslPreprocessor.preprocessSource(archive, "shaders/world1/final.fsh",
                    source, ShaderStage.FRAGMENT, Map.of(), Map.of(), null, null,
                    PassKind.FULLSCREEN, false, -1f, new VaryingLocationTable());
            var bindings = result.samplerBindings();
            assertEquals(2, bindings.size());
            assertTrue(bindings.get(0).slot() != bindings.get(1).slot());
            for (var binding : bindings) {
                assertEquals("colortex5", binding.canonicalName());
                assertEquals(5, LegacyIrisPackLoader.toBinding(0, "final", binding, 4,
                        java.util.Set.of(), Map.of()).index());
            }
        }
    }

    @Test
    void dimensionProgramsUseTheRequestedFolderAndScopedSettings() throws Exception {
        Path shaders = Files.createDirectories(tempDir.resolve("shaders"));
        Files.writeString(shaders.resolve("shaders.properties"),
                "program.world0/composite.enabled=false\nprogram.world-1/composite.enabled=true\n");
        Files.writeString(shaders.resolve("final.fsh"), "root");
        for (int id : new int[]{-1, 0, 1}) {
            Files.writeString(Files.createDirectories(shaders.resolve("world" + id)).resolve("final.fsh"), "local");
        }
        Files.writeString(shaders.resolve("world0/only.fsh"), "overworld");
        try (var archive = ShaderPackArchive.open(tempDir)) {
            for (int id : new int[]{0, -1, 1, 0}) {
                var cfg = IrisPropertiesAndOptionParser.parse(archive, Map.of(), id).packConfig();
                assertEquals("shaders/world" + id + "/final.fsh",
                        LegacyIrisPackLoader.findShaderFile(archive, cfg, "final.fsh").orElseThrow());
                assertEquals(id == 0, LegacyIrisPackLoader.findShaderFile(archive, cfg, "only.fsh").isPresent());
                assertEquals(id != 0, cfg.programEnabled().getOrDefault("composite", true));
            }
        }
    }

    @Test
    void syncedTimeAdvancesEvenIfWorldClockIsFrozen() throws Exception {
        Files.createDirectories(tempDir.resolve("shaders"));
        try (var archive = ShaderPackArchive.open(tempDir)) {
            var source = """
                    #ifdef EUPHORIA_PATCHES_UNIFORMS
                    uniform float euphoriaPatchesFrozenTimeOffset = 0.0;
                    uniform int euphoriaPatchesCurrentDayMillis = -1;
                    #endif
                    uniform float rainStrength;
                    void main() {
                        #ifdef EUPHORIA_PATCHES_UNIFORMS
                        gl_FragColor = vec4(euphoriaPatchesFrozenTimeOffset, float(euphoriaPatchesCurrentDayMillis), rainStrength, 1.0);
                        #else
                        gl_FragColor = vec4(0.0);
                        #endif
                    }
                    """;
            var glsl = LegacyGlslPreprocessor.preprocessSource(archive, "shaders/final.fsh",
                    source, ShaderStage.FRAGMENT, Map.of(), Map.of(), null, null,
                    PassKind.FULLSCREEN, false, -1f, new VaryingLocationTable()).preprocessedGlsl();
            assertTrue(glsl.contains("_m_camFract_rainF.w"));
            assertTrue(glsl.contains("_m_prevCamInt.w"));
            assertTrue(glsl.contains("_m_shLightPos_rain.w"));
        }
    }

    @Test
    void cameraFlagsAreFrameInputsEvenWhenThePackProvidesDefaults() throws Exception {
        Files.createDirectories(tempDir.resolve("shaders"));
        try (var archive = ShaderPackArchive.open(tempDir)) {
            var source = """
                    uniform bool isRightHanded = true;
                    uniform bool is_invisible = false;
                    uniform bool isElytraFlying = false;
                    uniform bool heavyFog = false;
                    uniform float isCurrentBiomeModded = 0.0;
                    uniform int hideGUI;
                    uniform bool isSpectator;
                    uniform bool isFirstPerson;
                    void main() {
                        bool visible = isRightHanded && !is_invisible && !isSpectator && isFirstPerson;
                        gl_FragColor = vec4(float(visible), float(isElytraFlying || heavyFog), isCurrentBiomeModded, float(hideGUI));
                    }
                    """;
            var glsl = LegacyGlslPreprocessor.preprocessSource(archive, "shaders/final.fsh",
                    source, ShaderStage.FRAGMENT, Map.of(), Map.of(), null, null,
                    PassKind.FULLSCREEN, false, -1f, new VaryingLocationTable()).preprocessedGlsl();
            for (String name : java.util.List.of("isRightHanded", "is_invisible", "isElytraFlying", "heavyFog",
                    "isCurrentBiomeModded", "hideGUI", "isSpectator", "isFirstPerson")) {
                assertTrue(glsl.lines().anyMatch(line -> line.contains(name + " = ") && line.contains("_m_camInt.w")), name);
            }
        }
    }

    @Test
    void multilineGlobalsRunAfterFrameUniformsInDeclarationOrder() throws Exception {
        Files.createDirectories(tempDir.resolve("shaders"));
        try (var archive = ShaderPackArchive.open(tempDir)) {
            var source = """
                    uniform vec3 skyColor;
                    vec3 baseTint = skyColor * 0.5;
                    vec3 horizon = baseTint
                                 + skyColor * 0.25;
                    vec3 reflected =
                        mix(horizon, baseTint, 0.2);
                    void main() {
                        gl_FragColor = vec4(reflected, 1.0);
                    }
                    """;
            var glsl = LegacyGlslPreprocessor.preprocessSource(archive, "shaders/sky.fsh",
                    source, ShaderStage.FRAGMENT, Map.of(), Map.of(), null, null,
                    PassKind.GBUFFER_GENERAL, false, -1f, new VaryingLocationTable()).preprocessedGlsl();
            assertTrue(glsl.contains("vec3 horizon;"));
            assertTrue(glsl.contains("vec3 reflected;"));
            var body = glsl.substring(glsl.indexOf("void main()"));
            assertTrue(body.indexOf("_m_ginit_2();") > body.indexOf("_m_ginit_1();"));
            assertTrue(body.indexOf("_m_ginit_3();") > body.indexOf("_m_ginit_2();"));
        }
    }

    @Test
    void customBooleanIsConvertedOnceInBothStages() throws Exception {
        Files.createDirectories(tempDir.resolve("shaders"));
        var archive = ShaderPackArchive.open(tempDir);
        var evaluator = new IrisExpressionEvaluator(java.util.List.of(
                new IrisPropertiesAndOptionParser.CustomUniformDecl(true, "bool", "isOnGround", "true"),
                new IrisPropertiesAndOptionParser.CustomUniformDecl(true, "float", "weight", "0.5"),
                new IrisPropertiesAndOptionParser.CustomUniformDecl(true, "int", "indexValue", "1")));
        for (var stage : java.util.List.of(ShaderStage.VERTEX, ShaderStage.FRAGMENT)) {
            boolean vertex = stage == ShaderStage.VERTEX;
            String source = """
                    uniform bool isOnGround;
                    uniform bool weight;
                    uniform bool indexValue;
                    void main() {
                        float shade = !isOnGround && (weight || !indexValue) ? 0.0 : 1.0;
                        %s = vec4(shade);
                    }
                    """.formatted(vertex ? "gl_Position" : "gl_FragColor");
            String glsl = LegacyGlslPreprocessor.preprocessSource(archive,
                    "shaders/gbuffers_basic." + (vertex ? "vsh" : "fsh"), source, stage,
                    Map.of(), Map.of(), evaluator, null, PassKind.GBUFFER_TERRAIN,
                    false, -1.0f, new VaryingLocationTable()).preprocessedGlsl();
            assertTrue(glsl.contains("isOnGround = (_m_customU[0].x != 0.0);"), glsl);
            assertTrue(glsl.contains("weight = bool((_m_customU[1].x));"), glsl);
            assertTrue(glsl.contains("indexValue = bool(int(_m_customU[2].x));"), glsl);
        }
    }

    @Test
    void separateSmoothCallsWithTheSamePackIdKeepIndependentBrightness() {
        var evaluator = new IrisExpressionEvaluator(java.util.List.of(
                new IrisPropertiesAndOptionParser.CustomUniformDecl(true, "float", "eyeBrightnessM",
                        "smooth(4, eyeBrightness.y / 240.0, 5, 5)"),
                new IrisPropertiesAndOptionParser.CustomUniformDecl(true, "float", "eyeBrightnessM2",
                        "smooth(4, if(eyeBrightness.y > 239.0, 1, 0), 2, 2)")));
        var type = IrisExpressionEvaluator.FrameInputProvider.class;
        int[] sky = {240};
        var input = type.cast(java.lang.reflect.Proxy.newProxyInstance(type.getClassLoader(),
                new Class<?>[]{type}, (proxy, method, args) -> {
                    if (method.getName().equals("frameTime")) return .1f;
                    if (method.getName().equals("eyeBrightnessY")) return sky[0];
                    return 0;
                }));
        float[] slots = new float[256];
        evaluator.evaluateAll(input, slots);
        assertEquals(1f, slots[0]);
        assertEquals(1f, slots[4]);
        sky[0] = 176;
        for (int i = 0; i < 60; i++) evaluator.evaluateAll(input, slots);
        assertEquals(176f / 240f, slots[0], .0001f);
        assertEquals(0f, slots[4], .0001f);
    }

    @Test
    void smoothUsesTenthsOfSecondsAndSeparateRiseAndFall() {
        var evaluator = new IrisExpressionEvaluator(java.util.List.of(
                new IrisPropertiesAndOptionParser.CustomUniformDecl(true, "float", "weight", "smooth(rainStrength, 10, 20)")));
        var type = IrisExpressionEvaluator.FrameInputProvider.class;
        float[] sample = {0f, 0f};
        var input = type.cast(java.lang.reflect.Proxy.newProxyInstance(type.getClassLoader(),
                new Class<?>[]{type}, (proxy, method, args) -> sample[method.getName().equals("frameTime") ? 0 : 1]));
        float[] slots = new float[256];
        evaluator.evaluateAll(input, slots);
        sample[0] = sample[1] = 1f;
        evaluator.evaluateAll(input, slots);
        assertEquals(.5f, slots[0], 1e-6f);
        sample[0] = 2f;
        sample[1] = 0f;
        evaluator.evaluateAll(input, slots);
        assertEquals(.25f, slots[0], 1e-6f);
        evaluator.resetSmoothState();
        evaluator.evaluateAll(input, slots);
        assertEquals(0f, slots[0]);
    }

    @Test
    void euphoriaBiomeFlagSelectsNativeBranchAndTracksCurrentBiome() {
        String selected = IrisGlslPreprocessorEvaluator.preprocessProperties("""
                #ifdef EUPHORIA_PATCHES_IS_CURRENT_BIOME_MODDED_UNIFORM
                uniform.float.inVanillaEnd = if(!euphoriaPatchesIsCurrentBiomeModded, 1, 0)
                #else
                uniform.float.inVanillaEnd = if(biome == BIOME_THE_END, 1, 0)
                #endif
                """, Map.of(), Map.of());
        assertTrue(selected.contains("!euphoriaPatchesIsCurrentBiomeModded"), selected);
        var evaluator = new IrisExpressionEvaluator(java.util.List.of(
                new IrisPropertiesAndOptionParser.CustomUniformDecl(true, "float", "inVanillaEnd",
                        selected.split("=", 2)[1].trim())));
        var type = IrisExpressionEvaluator.FrameInputProvider.class;
        boolean[] modded = {false};
        var input = type.cast(java.lang.reflect.Proxy.newProxyInstance(type.getClassLoader(),
                new Class<?>[]{type}, (proxy, method, args) -> {
                    assertEquals("isCurrentBiomeModded", method.getName());
                    return modded[0];
                }));
        float[] slots = new float[256];
        for (boolean value : new boolean[]{false, true, false}) {
            modded[0] = value;
            evaluator.evaluateAll(input, slots);
            assertEquals(value ? 0f : 1f, slots[0]);
        }
    }

    @Test
    void playerInputsChangeOnTheCurrentFrame() {
        var evaluator = new IrisExpressionEvaluator(java.util.List.of(
                new IrisPropertiesAndOptionParser.CustomUniformDecl(true, "bool", "isOnGround", "is_on_ground"),
                new IrisPropertiesAndOptionParser.CustomUniformDecl(true, "bool", "crouch", "is_sneaking"),
                new IrisPropertiesAndOptionParser.CustomUniformDecl(true, "bool", "running", "is_sprinting")));
        var type = IrisExpressionEvaluator.FrameInputProvider.class;
        var flags = new java.util.HashSet<String>();
        var input = type.cast(java.lang.reflect.Proxy.newProxyInstance(type.getClassLoader(),
                new Class<?>[]{type}, (proxy, method, args) -> flags.contains(method.getName())));
        float[] slots = new float[256];
        for (String state : java.util.List.of("isOnGround", "isSprinting", "", "isOnGround", "isSneaking")) {
            flags.clear();
            flags.add(state);
            evaluator.evaluateAll(input, slots);
            assertEquals(flags.contains("isOnGround") ? 1f : 0f, slots[0]);
            assertEquals(flags.contains("isSneaking") ? 1f : 0f, slots[4]);
            assertEquals(flags.contains("isSprinting") ? 1f : 0f, slots[8]);
        }
    }

    @Test
    void shadowDistanceOptionReachesBothShaderAndCamera() throws Exception {
        Path root = Files.createDirectories(tempDir.resolve("shaders"));
        Files.writeString(root.resolve("common.glsl"), """
                // const float shadowDistance = 444.0;
                const float shadowDistance = 192.0; //[96.0 128.0 192.0]
                const float otherDistance = 192.0;
                """);
        try (var archive = ShaderPackArchive.open(tempDir)) {
            for (String requested : new String[]{"96.0", "128.0", "192.0", "1.0", "1.0; discard"}) {
                var parsed = IrisPropertiesAndOptionParser.parse(archive, Map.of("shadowDistance", requested));
                var result = IrisGlslPreprocessorEvaluator.preprocessShaderSource(archive, "shaders/test.fsh",
                        "#include \"/common.glsl\"\n", parsed.effectiveDefines(), parsed.optionKinds(), null);
                String expected = requested.startsWith("1.0") ? "192.0" : requested;
                assertTrue(result.activeGlsl().contains("const float shadowDistance = " + expected + ";"),
                        result.activeGlsl());
                assertTrue(result.activeGlsl().contains("const float otherDistance = 192.0;"));
                assertEquals(Float.valueOf(expected), result.directives().shadowDistance());
            }
        }
    }

    @Test
    void keepsAnnotatedOptionsAndHonoursDisabledToggles() throws Exception {
        Path root = Files.createDirectories(tempDir.resolve("shaders"));
        Files.writeString(root.resolve("common.glsl"), """
                #define DURATION 28 // [1 7 28] duration in days
                #define SHAPE 1.50 //[1.00 1.50 2.00] // ratio
                #define SHOW_EDGE
                #ifdef SHOW_EDGE
                #define SHOULD_NOT_APPEAR
                #endif
                """);
        try (var archive = ShaderPackArchive.open(tempDir)) {
            var parsed = IrisPropertiesAndOptionParser.parse(archive, Map.of("SHOW_EDGE", "false"));
            assertEquals("28", parsed.effectiveDefines().get("DURATION"));
            assertEquals("1.50", parsed.effectiveDefines().get("SHAPE"));
            var macros = IrisGlslPreprocessorEvaluator.buildBaseMacros(
                    parsed.effectiveDefines(), parsed.optionKinds(), null);
            assertFalse(macros.containsKey("SHOW_EDGE"));
        }
    }

    @Test
    void versionMacrosMatchPinnedIrisAndMinecraft() {
        var macros = IrisGlslPreprocessorEvaluator.buildBaseMacros(Map.of(), Map.of(), null);
        assertEquals("260401", macros.get("MC_VERSION"));
        assertEquals("11205", macros.get("IRIS_VERSION"));
        assertEquals("41", macros.get("MC_GL_VERSION"));
        assertEquals("410", macros.get("MC_GLSL_VERSION"));
    }

    @Test
    void testDrawUboLayout512Bytes() {
        assertEquals(512, IrisUniformLayout.DRAW_UBO_BYTES);
        assertEquals(512L, IrisUniformLayout.IRIS_DRAW_LAYOUT.byteSize());
        String uboDecl = IrisUniformLayout.emitCanonicalUboDeclarations(true);
        assertTrue(uboDecl.contains("vec4 _metality_ColorModulator;"));
        assertTrue(uboDecl.contains("vec4 _metality_EntityColor;"));
    }

    @Test
    void sectionTerrainAndShadowsUseTheSameValidatedPlantOffset() throws Exception {
        Files.createDirectories(tempDir.resolve("shaders"));
        try (var archive = ShaderPackArchive.open(tempDir)) {
            for (var kind : new PassKind[]{PassKind.GBUFFER_TERRAIN, PassKind.SHADOW}) {
                String source = LegacyGlslPreprocessor.preprocessSource(
                        archive, "shaders/test.vsh", "void main() { gl_Position = ftransform(); }",
                        ShaderStage.VERTEX, Map.of(), Map.of(), null, null, kind, false, -1f,
                        new VaryingLocationTable()).preprocessedGlsl();
                // Metal's fast maths does not keep 15.0 / 15.0 equal to 1.0, so a float comparison here
                // shifts some full blocks and opens a gap round them.
                int check = source.indexOf("if (any(notEqual(_m_offset, ivec3(0))))");
                assertTrue(check > source.indexOf("ivec3 _m_offset = _m_packed - 7 - _m_cell * 15;") && check > 0);
                assertFalse(source.contains("notEqual(_m_cell, _m_base)"));
                int restore = source.indexOf("_m_base = vec3(_m_cell) + _m_jitter;");
                assertTrue(source.indexOf("equal(ivec3(round(_m_jitter * 15.0)), _m_offset)") > check);
                assertTrue(restore > check && restore < source.indexOf("_m_pos = _m_base +"));
            }
        }
    }

    @Test
    void sectionEmissionComesFromBlockStateNotLightCoordinates() throws Exception {
        Files.createDirectories(tempDir.resolve("shaders"));
        try (var archive = ShaderPackArchive.open(tempDir)) {
            for (var kind : new PassKind[]{PassKind.GBUFFER_TERRAIN, PassKind.SHADOW}) {
                String source = LegacyGlslPreprocessor.preprocessSource(
                        archive, "shaders/test.vsh", "void main() { gl_Position = ftransform(); }",
                        ShaderStage.VERTEX, Map.of(), Map.of(), null, null, kind, false, -1f,
                        new VaryingLocationTable()).preprocessedGlsl();
                assertTrue(source.contains("float _m_emission = 0.0;"));
                assertTrue(source.contains("_m_emission = float((_m_xyz >> 24u) & 15u);"));
                assertTrue(source.contains("* 64.0, _m_emission);"));
                assertFalse(source.contains("clamp(_m_uv2.x / 240.0"));
            }
        }
        assertEquals("1", IrisGlslPreprocessorEvaluator.buildBaseMacros(Map.of(), Map.of(), null)
                .get("IRIS_FEATURE_BLOCK_EMISSION_ATTRIBUTE"));
    }


    @Test
    void cutoutsHonourThePerDrawAlphaReferenceAboveTheProgramFloor() throws Exception {
        Files.createDirectories(tempDir.resolve("shaders"));
        try (var archive = ShaderPackArchive.open(tempDir)) {
            for (var kind : new PassKind[]{PassKind.GBUFFER_TERRAIN, PassKind.SHADOW}) {
                String source = LegacyGlslPreprocessor.preprocessSource(
                        archive, "shaders/test.fsh", "void main() { gl_FragData[0] = vec4(1.0); }",
                        ShaderStage.FRAGMENT, Map.of(), Map.of(), null, null, kind, false, 0.1f,
                        new VaryingLocationTable()).preprocessedGlsl();
                assertTrue(source.contains(
                        "if (_metality_fragData_0.a <= max(0.1, _metality_ChunkOffsetAndAlphaRef.w)) { discard; }"),
                        kind.name());
            }
        }
    }

    @Test
    void texelInsetOnlyAppliesToTerrainAndShadowPrograms() throws Exception {
        Files.createDirectories(tempDir.resolve("shaders"));
        try (var archive = ShaderPackArchive.open(tempDir)) {
            for (var kind : new PassKind[]{PassKind.GBUFFER_TERRAIN, PassKind.SHADOW,
                    PassKind.GBUFFER_GENERAL, PassKind.FULLSCREEN}) {
                String source = LegacyGlslPreprocessor.preprocessSource(
                        archive, "shaders/test.vsh", "void main() { gl_Position = ftransform(); }",
                        ShaderStage.VERTEX, Map.of(), Map.of(), null, null, kind, false, -1f,
                        new VaryingLocationTable()).preprocessedGlsl();
                boolean inset = kind == PassKind.GBUFFER_TERRAIN || kind == PassKind.SHADOW;
                assertEquals(inset, source.contains("vec2 _m_grid ="), kind.name());
                if (inset) {
                    assertTrue(source.contains("if (_m_fmt == 1u || _m_fmt == 13u) {"));
                    assertTrue(source.contains("vec2 _m_grid = max(_m_extraFloat0.zw, vec2(1.0)) * 16.0;"));
                    assertTrue(source.contains("sign(_m_midUv.xy - _m_uv0)"));
                    assertTrue(source.indexOf("_m_grid =") > source.indexOf("_m_midUv = vec4(0.25"));
                    assertTrue(source.indexOf("_m_grid =") < source.indexOf("vaUV0 = _m_uv0;"));
                }
            }
        }
    }

    @Test
    void testUnusedSamplerStrippingPrioritySlotsQuadAlignmentAndColorModulator() throws Exception {
        Path packDir = tempDir.resolve("test_pack");
        Files.createDirectories(packDir.resolve("shaders"));
        ShaderPackArchive archive = ShaderPackArchive.open(packDir);

        StringBuilder fragSrc = new StringBuilder();
        for (int i = 0; i < 16; ++i) {
            fragSrc.append("uniform sampler2D colortex").append(i).append(";\n");
        }
        fragSrc.append("uniform sampler2D tex;\n");
        fragSrc.append("uniform sampler2D shadowtex0;\n");
        fragSrc.append("uniform sampler2D depthtex0;\n");
        fragSrc.append("varying vec2 uv;\n");
        fragSrc.append("void main() {\n");
        fragSrc.append("    vec4 c = texture2D(tex, uv) * texture2D(colortex2, uv) * texture2D(shadowtex0, uv);\n");
        fragSrc.append("    /* DRAWBUFFERS:0 */\n");
        fragSrc.append("    gl_FragData[0] = c;\n");
        fragSrc.append("}\n");

        VaryingLocationTable varyings = new VaryingLocationTable();
        String vshSrc = """
                varying vec2 uv;
                void main() {
                    uv = gl_MultiTexCoord0.xy;
                    gl_Position = ftransform();
                }
                """;
        PreprocessResult vsRes = LegacyGlslPreprocessor.preprocessSource(
                archive, "shaders/gbuffers_water.vsh", vshSrc, ShaderStage.VERTEX,
                Map.of(), Map.of(), null, null, PassKind.GBUFFER_TERRAIN, false, -1.0f, varyings
        );
        PreprocessResult fsRes = LegacyGlslPreprocessor.preprocessSource(
                archive, "shaders/gbuffers_water.fsh", fragSrc.toString(), ShaderStage.FRAGMENT,
                Map.of(), Map.of(), null, null, PassKind.GBUFFER_TERRAIN, false, -1.0f, varyings
        );

        String vsGlsl = vsRes.preprocessedGlsl();
        assertTrue(vsGlsl.contains("_m_fmt == 14u"));
        assertTrue(vsGlsl.contains("gl_Position = vec4(_m_skyTriangle, 1.0, 1.0)"));
        assertTrue(vsGlsl.contains("_m_fmt == 13u"));
        assertTrue(vsGlsl.contains("_instWords[_m_ib + 5u]"));
        assertTrue(vsGlsl.contains("_m_face + 5u"));
        assertTrue(vsGlsl.contains("_m_bvMod4 = (uint(_metality_DrawMeta.w) >> 18u) & 3u;"), vsGlsl);
        assertTrue(vsGlsl.contains("(((uint(gl_VertexID) - _m_bvMod4) & ~3u) + _m_bvMod4) * _m_strideW"), vsGlsl);
        assertTrue(vsGlsl.contains("} else if (_m_fmt == 4u) {\n        _m_col = _metality_ColorModulator;"), vsGlsl);
        assertTrue(vsGlsl.contains("} else if (_m_fmt == 6u) {\n        _m_uv0 = _m_f2(_m_w + 3u);\n        _m_col = _metality_ColorModulator;"), vsGlsl);

        // 19 declared samplers, only 3 referenced -> 16 stripped, all active slots < 16 with tier-0 first
        assertEquals(3, fsRes.samplerBindings().size(), "Only used samplers should remain");
        SamplerBindingSpec gtex = fsRes.samplerBindings().stream()
                .filter(s -> "gtexture".equals(s.canonicalName())).findFirst().orElse(null);
        SamplerBindingSpec stex = fsRes.samplerBindings().stream()
                .filter(s -> "shadowtex0".equals(s.canonicalName())).findFirst().orElse(null);
        SamplerBindingSpec ctex2 = fsRes.samplerBindings().stream()
                .filter(s -> "colortex2".equals(s.canonicalName())).findFirst().orElse(null);
        assertNotNull(gtex);
        assertNotNull(stex);
        assertNotNull(ctex2);
        assertTrue(gtex.slot() < 16 && stex.slot() < 16 && ctex2.slot() < 16);
        assertTrue(gtex.slot() < ctex2.slot() && stex.slot() < ctex2.slot());
        assertFalse(fsRes.samplerBindings().stream().anyMatch(s -> "colortex0".equals(s.canonicalName())));
        assertFalse(fsRes.samplerBindings().stream().anyMatch(s -> "depthtex0".equals(s.canonicalName())));
    }

    @Test
    void waterAndCompositeCanReadTheSameColorTextureAtDifferentMipLevels() {
        var reflection = new SamplerBindingSpec(8, "colortex5", "sampler2D", false, false, false);
        var water = LegacyIrisPackLoader.toBinding(0, "gbuffers_water", reflection, 4,
                java.util.Set.of(), Map.of());
        var composite = LegacyIrisPackLoader.toBinding(0, "composite", reflection, 4,
                java.util.Set.of(), Map.of(5, true));
        assertEquals(5, water.index());
        assertEquals(5, composite.index());
        assertEquals(4 | 8, water.flags());
        assertEquals(4, composite.flags());
    }

    @Test
    void resolvesEmptyHandsAndHeldItemsFromActivePackBranch(@TempDir Path root) throws Exception {
        Files.createDirectories(root.resolve("shaders"));
        Files.writeString(root.resolve("shaders/item.properties"), """
                item.40008 = air
                #if MC_VERSION >= 12111
                item.44002 = minecraft:torch \\
                    mod:torch
                #else
                item.12 = torch
                #endif
                """);
        try (var archive = ShaderPackArchive.open(root)) {
            var ids = IrisPropertiesAndOptionParser.parse(archive, Map.of()).packConfig().itemIdMap();
            assertEquals(Map.of("minecraft:air", 40008, "minecraft:torch", 44002, "mod:torch", 44002), ids);
        }
    }
    @Test
    void waterSurfaceOverAquaticPlantsUsesPackWaterIdOnlyInFluidStage() throws Exception {
        var plants = Map.of("seagrass", 451, "kelp", 451, "tall_seagrass", 451, "kelp_plant", 451);
        assertEquals(451, LegacyIrisRuntimePack.sharedAquaticId(plants));
        assertEquals(0, LegacyIrisRuntimePack.sharedAquaticId(Map.of("seagrass", 451, "kelp", 22)));
        assertEquals(0, LegacyIrisRuntimePack.sharedAquaticId(Map.of("seagrass", 65536)));
        assertEquals(0, LegacyIrisRuntimePack.sharedAquaticId(Map.of()));
        Files.createDirectories(tempDir.resolve("shaders"));
        try (var archive = ShaderPackArchive.open(tempDir)) {
            String source = LegacyGlslPreprocessor.preprocessSource(
                    archive, "shaders/gbuffers_water.vsh", "void main() { gl_Position = ftransform(); }",
                    ShaderStage.VERTEX, Map.of(), Map.of(), null, null, PassKind.GBUFFER_TERRAIN, false, -1f,
                    new VaryingLocationTable()).preprocessedGlsl();
            int stage = source.indexOf("if (_metality_DrawMeta.x == 17 && _m_extraFloat0.y > 0.5)");
            assertTrue(stage > 0);
            int match = source.indexOf("_m_blkId == _m_aquaticId", stage);
            assertTrue(match > stage && match < source.indexOf("_m_blkId = int(_m_extraFloat0.y", stage));
        }
    }
}
