package dev.metality.shader.legacy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.metality.nativebridge.MetalityFFM;
import dev.metality.shader.legacy.LegacyGlslPreprocessor.PassKind;
import dev.metality.shader.legacy.LegacyGlslPreprocessor.SamplerBindingSpec;
import dev.metality.shader.legacy.LegacyGlslPreprocessor.VaryingLocationTable;
import dev.metality.spi.GlslSpirvTranspilerSpi.ShaderStage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Distant Horizons support in the Iris-legacy path, compared with Iris 1.12.5 behaviour. */
public final class DistantHorizonsLegacyTest {

    @TempDir
    Path tempDir;

    @AfterEach
    void off() {
        DistantHorizonsSupport.setActive(false);
    }

    @Test
    void macrosFollowDistantHorizonsRenderingAsIrisDoes() {
        var off = IrisGlslPreprocessorEvaluator.buildBaseMacros(Map.of(), Map.of(), "PROGRAM_FINAL");
        assertFalse(off.containsKey("DISTANT_HORIZONS"));
        assertFalse(off.containsKey("DH_BLOCK_GRASS"));

        DistantHorizonsSupport.setActive(true);
        var on = IrisGlslPreprocessorEvaluator.buildBaseMacros(Map.of(), Map.of(), "PROGRAM_FINAL");
        assertEquals("1", on.get("DISTANT_HORIZONS"));
        assertEquals("0", on.get("DH_BLOCK_UNKNOWN"));
        assertEquals("1", on.get("DH_BLOCK_LEAVES"));
        assertEquals("6", on.get("DH_BLOCK_LAVA"));
        assertEquals("8", on.get("DH_BLOCK_SNOW"));
        assertEquals("12", on.get("DH_BLOCK_WATER"));
        assertEquals("13", on.get("DH_BLOCK_GRASS"));
        assertEquals("15", on.get("DH_BLOCK_ILLUMINATED"));
        // Needs DH's block texture atlas, which Metality does not supply.
        assertFalse(on.containsKey("DISTANT_HORIZONS_TEXTURES"));
    }

    @Test
    void dhProgramsAreFoundOnlyWhileDistantHorizonsRenders() throws Exception {
        Path shaders = Files.createDirectories(tempDir.resolve("shaders"));
        for (String p : List.of("gbuffers_terrain", "dh_terrain", "dh_water")) {
            Files.writeString(shaders.resolve(p + ".vsh"), "void main() { gl_Position = ftransform(); }");
            Files.writeString(shaders.resolve(p + ".fsh"), "void main() { gl_FragData[0] = vec4(1.0); }");
        }
        try (var archive = ShaderPackArchive.open(tempDir)) {
            var cfg = IrisPropertiesAndOptionParser.parse(archive, Map.of(), 0).packConfig();
            var without = LegacyIrisPackLoader.discoverOrderedPasses(archive, cfg);
            assertTrue(without.stream().noneMatch(p -> p.name().startsWith("dh_")), without.toString());

            DistantHorizonsSupport.setActive(true);
            var with = LegacyIrisPackLoader.discoverOrderedPasses(archive, cfg);
            var terrain = with.stream().filter(p -> p.name().equals("dh_terrain")).findFirst().orElseThrow();
            var water = with.stream().filter(p -> p.name().equals("dh_water")).findFirst().orElseThrow();
            assertEquals(LegacyIrisRuntimePack.SLOT_DH_TERRAIN, terrain.gbufferSlot());
            assertEquals(LegacyIrisRuntimePack.SLOT_DH_WATER, water.gbufferSlot());
            assertEquals(PassKind.GBUFFER_DH, terrain.passKind());
            assertEquals(MetalityFFM.IRIS_STAGE_GBUFFER, terrain.stageKind());
            // Everything else is unchanged and in the same order.
            assertEquals(without, with.stream().filter(p -> !p.name().startsWith("dh_")).toList());
        }
    }

    @Test
    void aPackWithoutDhTerrainGetsNoDhPrograms() throws Exception {
        Path shaders = Files.createDirectories(tempDir.resolve("shaders"));
        Files.writeString(shaders.resolve("dh_water.fsh"), "void main() { gl_FragData[0] = vec4(1.0); }");
        try (var archive = ShaderPackArchive.open(tempDir)) {
            DistantHorizonsSupport.setActive(true);
            var cfg = IrisPropertiesAndOptionParser.parse(archive, Map.of(), 0).packConfig();
            assertTrue(LegacyIrisPackLoader.discoverOrderedPasses(archive, cfg).stream()
                    .noneMatch(p -> p.name().startsWith("dh_")), "Iris treats a pack without dh_terrain as incompatible");
        }
    }

    @Test
    void dhDepthSamplersBindToDistantHorizonsDepth() {
        for (var e : Map.of("dhDepthTex", 0, "dhDepthTex0", 0, "dhDepthTex1", 1).entrySet()) {
            var spec = new SamplerBindingSpec(3, LegacyGlslPreprocessor.canonicalSamplerName(e.getKey()),
                    "sampler2D", false, false, false);
            var b = LegacyIrisPackLoader.toBinding(MetalityFFM.IRIS_STAGE_COMPOSITE, "composite", spec, 4, Set.of(), Map.of());
            assertEquals(MetalityFFM.IRIS_SAMP_DHDEPTH, b.kind(), e.getKey());
            assertEquals(e.getValue(), b.index(), e.getKey());
        }
    }

    @Test
    void dhUniformsReadTheFrameNotZero() throws Exception {
        Files.createDirectories(tempDir.resolve("shaders"));
        try (var archive = ShaderPackArchive.open(tempDir)) {
            var source = """
                    uniform mat4 dhProjection;
                    uniform mat4 dhProjectionInverse;
                    uniform mat4 dhPreviousProjection;
                    uniform float dhNearPlane;
                    uniform float dhFarPlane;
                    uniform int dhRenderDistance;
                    void main() {
                        gl_FragData[0] = vec4(dhProjection[2][2] + dhProjectionInverse[3][3] + dhPreviousProjection[3][2],
                                dhNearPlane, dhFarPlane, float(dhRenderDistance));
                    }
                    """;
            var glsl = LegacyGlslPreprocessor.preprocessSource(archive, "shaders/composite.fsh", source,
                    ShaderStage.FRAGMENT, Map.of(), Map.of(), null, null, PassKind.FULLSCREEN, false, -1f,
                    new VaryingLocationTable()).preprocessedGlsl();
            for (String name : List.of("dhProjection", "dhProjectionInverse", "dhPreviousProjection",
                    "dhNearPlane", "dhFarPlane", "dhRenderDistance")) {
                assertNotNull(IrisUniformLayout.standardUniformMacro(name), name);
                assertFalse(glsl.contains(name + " = mat4(0") || glsl.contains(name + " = 0"), name + " left at zero");
            }
            assertTrue(glsl.contains("_m_reservedMat0[1]"), "DH near and far come from the frame block");
            assertFalse(glsl.contains("inverse("), "the inverse is built from the near and far planes");
        }
    }

    /** The end flash keeps column 0 of the spare matrix; DH uses columns 1 and 2. */
    @Test
    void dhLanesDoNotOverlapTheEndFlash() {
        for (String flash : List.of("endFlashPosition", "previousEndFlashIntensity")) {
            assertTrue(IrisUniformLayout.standardUniformMacro(flash).contains("_m_reservedMat0[0]"));
        }
        for (String dh : List.of("dhNearPlane", "dhFarPlane", "dhRenderDistance")) {
            assertFalse(IrisUniformLayout.standardUniformMacro(dh).contains("_m_reservedMat0[0]"), dh);
        }
    }

    @Test
    void dhVertexShaderDecodesTheIrisLodLayout() throws Exception {
        Files.createDirectories(tempDir.resolve("shaders"));
        try (var archive = ShaderPackArchive.open(tempDir)) {
            var source = """
                    flat out int mat;
                    out vec2 lm;
                    void main() {
                        mat = dhMaterialId;
                        lm = (gl_TextureMatrix[1] * gl_MultiTexCoord1).xy;
                        gl_Position = gl_ProjectionMatrix * gl_ModelViewMatrix * gl_Vertex;
                    }
                    """;
            var glsl = LegacyGlslPreprocessor.preprocessSource(archive, "shaders/dh_terrain.vsh", source,
                    ShaderStage.VERTEX, Map.of(), Map.of(), null, null, PassKind.GBUFFER_DH, false, -1f,
                    new VaryingLocationTable()).preprocessedGlsl();
            assertTrue(glsl.contains("int dhMaterialId;"), "Iris declares dhMaterialId as a global");
            assertTrue(glsl.contains("65536.0"), "large LOD coordinates wrap as in Iris");
            assertTrue(glsl.contains("/ 256.0"), "sub-block offsets are in 256ths");
            assertTrue(glsl.contains("_metality_ChunkOffsetAndAlphaRef.xyz"), "modelOffset comes from the draw");
            assertFalse(glsl.contains("_m_fmt == 13u"), "no vanilla section decode in DH programs");
        }
    }

    /** Without DH, a program that never mentions it must compile to the same text as before. */
    @Test
    void materialConstantsReachTheShaderCompiler() throws Exception {
        Files.createDirectories(tempDir.resolve("shaders"));
        try (var archive = ShaderPackArchive.open(tempDir)) {
            DistantHorizonsSupport.setActive(true);
            String shader = preprocessComposite(archive,
                    "void main() { gl_FragColor = vec4(float(DH_BLOCK_WATER + DH_BLOCK_LEAVES)); }");
            assertEquals(true, shader.contains("#define DH_BLOCK_WATER 12"));
            assertEquals(true, shader.contains("#define DH_BLOCK_LEAVES 1"));
        }
    }

    @Test
    void programsWithoutDhSymbolsAreUnchangedByDistantHorizons() throws Exception {
        Files.createDirectories(tempDir.resolve("shaders"));
        try (var archive = ShaderPackArchive.open(tempDir)) {
            var source = """
                    uniform sampler2D colortex0;
                    uniform sampler2D depthtex0;
                    void main() { gl_FragColor = texture2D(colortex0, vec2(texture2D(depthtex0, vec2(0.5)).r)); }
                    """;
            String before = preprocessComposite(archive, source);
            DistantHorizonsSupport.setActive(true);
            assertEquals(before, preprocessComposite(archive, source));
        }
    }

    private static String preprocessComposite(ShaderPackArchive archive, String source) {
        return LegacyGlslPreprocessor.preprocessSource(archive, "shaders/composite.fsh", source,
                ShaderStage.FRAGMENT, Map.of(), Map.of(), null, "PROGRAM_COMPOSITE", PassKind.FULLSCREEN, false, -1f,
                new VaryingLocationTable()).preprocessedGlsl();
    }
}
