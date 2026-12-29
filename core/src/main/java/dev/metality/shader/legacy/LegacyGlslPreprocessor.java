package dev.metality.shader.legacy;

import dev.metality.shader.legacy.IrisExpressionEvaluator.CustomUniformSlot;
import dev.metality.shader.legacy.IrisGlslPreprocessorEvaluator.ExtractedDirectives;
import dev.metality.shader.legacy.IrisGlslPreprocessorEvaluator.PreprocessedShader;
import dev.metality.shader.legacy.IrisPropertiesAndOptionParser.OptionKind;
import dev.metality.spi.GlslSpirvTranspilerSpi.ShaderStage;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Legacy Iris / OptiFine GLSL 預處理器與 Vulkan GLSL 450 相容層生成器（支援 GLSL 120–460）。
 */
public final class LegacyGlslPreprocessor {

    public enum PassKind {
        FULLSCREEN,
        GBUFFER_TERRAIN,
        GBUFFER_GENERAL,
        SHADOW,
        /** dh_terrain and dh_water: Distant Horizons LOD vertices, decoded as Iris does. */
        GBUFFER_DH
    }

    public record SamplerBindingSpec(
            int slot,
            String canonicalName,
            String glslType,
            boolean isShadowCompare,
            boolean is3D,
            boolean isInteger
    ) {}

    public record PreprocessResult(
            String preprocessedGlsl,
            int[] renderTargets,
            int[] readColortexIndices,
            boolean readsDepth,
            boolean usesDiscard,
            boolean samplesNeighbors,
            ExtractedDirectives directives,
            List<SamplerBindingSpec> samplerBindings,
            /** A far terrain vertex shader that may draw geometry somewhere other than where its data says. */
            boolean movesVertices
    ) {}

    private static final Pattern COMMENT = Pattern.compile("//[^\\n]*|/\\*.*?\\*/", Pattern.DOTALL);
    private static final Pattern FAR_POSITION = Pattern.compile(
            "vec4 (\\w+)=gbufferModelViewInverse\\*gl_ModelViewMatrix\\*gl_Vertex;");

    private static final String[] SHADOWABLE_GLSL450_BUILTINS = {
            "tanh", "sinh", "cosh", "asinh", "acosh", "atanh",
            "fma", "round", "roundEven", "trunc", "isnan", "isinf"
    };
    private static final Pattern[] SHADOWABLE_BUILTIN_DEF_PATTERNS = new Pattern[SHADOWABLE_GLSL450_BUILTINS.length];
    private static final Pattern[] SHADOWABLE_BUILTIN_CALL_PATTERNS = new Pattern[SHADOWABLE_GLSL450_BUILTINS.length];
    static {
        for (int i = 0; i < SHADOWABLE_GLSL450_BUILTINS.length; ++i) {
            String fn = SHADOWABLE_GLSL450_BUILTINS[i];
            SHADOWABLE_BUILTIN_DEF_PATTERNS[i] = Pattern.compile(
                    "\\b(?:float|vec[234]|double|dvec[234]|int|ivec[234]|uint|uvec[234]|bool|bvec[234])\\s+" + fn + "\\s*\\("
            );
            SHADOWABLE_BUILTIN_CALL_PATTERNS[i] = Pattern.compile("(?<![A-Za-z0-9_.])" + fn + "(?=\\s*\\()");
        }
    }

    /**
     * 確保同一個 Shader Program 的 Vertex out 與 Fragment in 使用完全一致的 {@code layout(location = N)}。
     */
    public static final class VaryingLocationTable {
        private final Map<String, Integer> locations = new LinkedHashMap<>();
        private final Map<String, String> declaredInVsTypes = new LinkedHashMap<>();
        private final Map<String, String> declaredInVsQuals = new LinkedHashMap<>();
        private int nextLoc = 0;

        public int locationFor(String varyingName, String glslType) {
            return locations.computeIfAbsent(varyingName, _ -> {
                int loc = nextLoc;
                nextLoc += slotsForType(glslType);
                return loc;
            });
        }

        public int locationFor(String varyingName) {
            return locationFor(varyingName, "vec4");
        }

        public void recordVertexOutput(String name, String type, String qual) {
            declaredInVsTypes.put(name, type);
            declaredInVsQuals.put(name, qual != null ? qual : "");
        }

        public boolean hasVertexOutput(String name) {
            return declaredInVsTypes.containsKey(name);
        }

        public boolean hasAnyVertexOutputs() {
            return !declaredInVsTypes.isEmpty();
        }

        public String vertexQual(String name) {
            return declaredInVsQuals.getOrDefault(name, "");
        }

        private static int slotsForType(String t) {
            if ("mat4".equals(t)) return 4;
            if ("mat3".equals(t)) return 3;
            if ("mat2".equals(t)) return 2;
            return 1;
        }
    }

    private static final Pattern FRAG_DATA_PATTERN = Pattern.compile("\\bgl_FragData\\s*\\[\\s*([0-9]+)\\s*\\]");
    private static final Pattern LEGACY_GL_BUILTINS_PATTERN = Pattern.compile(
            "\\bgl_(ModelViewProjectionMatrix|ModelViewMatrixInverse|ProjectionMatrixInverse|ModelViewMatrix|ProjectionMatrix|TextureMatrix|NormalMatrix|Vertex|Color|Normal|MultiTexCoord0|MultiTexCoord1|FragColor)\\b"
    );
    private static final Pattern GLINT_CALL_PATTERN = Pattern.compile("\\bmc_(hasGlint|sampleGlint)\\b");
    private static final String GLINT_DRAW = "((_metality_DrawMeta.w & " + IrisUniformLayout.DRAW_GLINT + ") != 0)";
    private static final Pattern DH_TEXTURE_CALL_PATTERN = Pattern.compile("\\bdh_(hasTexture|sampleTexture|blockFaceUv)\\b");
    /**
     * Iris DHTerrainTransformer's texture helpers for dh_* fragment programs. The face coordinate is wrapped after its
     * derivative is taken, as DH's own shader does; Iris wraps it first, which picks a small mip along block edges.
     */
    private static final String DH_TEXTURE_FUNCTIONS = """
            in vec3 _m_dhBlockPos;
            flat in uvec2 _m_dhTexId;
            in vec2 _m_dhModelUv;
            flat in uint _m_dhUsesModelUv;
            uniform sampler2D dhBlockAtlas;
            bool dh_hasTexture() { return _m_dhTexId.x != 0u; }
            vec2 dh_blockFaceUv() {
                vec3 pos = _m_dhBlockPos;
                switch (_m_dhTexId.y) {
                    case 0u: return vec2(pos.x, 1.0 - pos.z);
                    case 1u: return vec2(pos.x, pos.z);
                    case 2u: return vec2(1.0 - pos.x, 1.0 - pos.y);
                    case 3u: return vec2(pos.x, 1.0 - pos.y);
                    case 4u: return vec2(pos.z, 1.0 - pos.y);
                    default: return vec2(1.0 - pos.z, 1.0 - pos.y);
                }
            }
            vec4 dh_sampleTexture() {
                vec2 atlasSize = vec2(textureSize(dhBlockAtlas, 0));
                vec2 origin = vec2(float(_m_dhTexId.x % 256u), float(_m_dhTexId.x / 256u)) * 16.0;
                vec2 face = (_m_dhUsesModelUv != 0u) ? min(_m_dhModelUv, vec2(0.999)) : dh_blockFaceUv();
                vec2 scale = 16.0 / atlasSize;
                vec4 tile = textureGrad(dhBlockAtlas, origin / atlasSize + fract(face) * scale, dFdx(face) * scale, dFdy(face) * scale);
                if (_m_dhUsesModelUv != 0u && dh_hasTexture()
                        && texelFetch(dhBlockAtlas, ivec2(origin + face * 16.0), 0).a == 0.0) {
                    discard;
                }
                return tile;
            }
            """;
    private static final Pattern LEGACY_CUSTOM_ATTRS_PATTERN = Pattern.compile(
            "\\b(mc_Entity|mc_midTexCoord|at_tangent|at_midBlock)\\b"
    );
    private static final Pattern COLORTEX_REF_PATTERN = Pattern.compile(
            "\\b(?:texture(?:2D|2DLod|2DProj|2DGrad|Lod|Grad|Proj|Gather|Fetch|Size)?|texelFetch(?:2D)?|imageLoad)\\s*\\(\\s*(?:gcolor\\b|gdepth\\b|gnormal\\b|composite\\b|gaux([1-4])\\b|colortex([0-9]+)\\b)"
    );
    private static final Pattern STAGE_DECL_PATTERN = Pattern.compile(
            "^(\\s*)(?:(flat|smooth|noperspective|centroid|sample)\\s+)?(attribute|varying|in|out)\\s+([A-Za-z_][A-Za-z0-9_]*)\\s+(.+);\\s*$"
    );
    private static final Pattern UNIFORM_DECL_PATTERN = Pattern.compile(
            "^\\s*uniform\\s+([A-Za-z_][A-Za-z0-9_]*)\\s+(.+);\\s*$"
    );
    private static final Pattern TOPLEVEL_GLOBAL_INIT_PATTERN = Pattern.compile(
            "^(\\s*)(const\\s+)?(bool|int|uint|float|vec2|vec3|vec4|ivec2|ivec3|ivec4|uvec2|uvec3|uvec4|mat2|mat3|mat4)\\s+(.+);\\s*$"
    );
    private static final Pattern VOID_MAIN_PATTERN = Pattern.compile(
            "\\bvoid\\s+main\\s*\\(\\s*(?:void)?\\s*\\)\\s*\\{"
    );

    private static final Set<String> OPAQUE_TYPES = Set.of(
            "sampler2D", "sampler3D", "samplerCube", "sampler2DShadow", "sampler2DArray",
            "sampler2DArrayShadow", "samplerBuffer", "isampler2D", "usampler2D", "isampler3D", "usampler3D",
            "isamplerBuffer", "usamplerBuffer"
    );

    private static final Set<String> SAFE_CONST_TOKENS = Set.of(
            "true", "false", "int", "float", "bool", "uint", "vec2", "vec3", "vec4",
            "ivec2", "ivec3", "ivec4", "mat2", "mat3", "mat4", "min", "max", "clamp",
            "abs", "floor", "ceil", "round", "fract", "sqrt", "pow", "sin", "cos", "tan"
    );

    private LegacyGlslPreprocessor() {}

    public static PreprocessResult preprocess(
            ShaderPackArchive archive,
            String entryFilePath,
            ShaderStage stage,
            Map<String, String> activeDefines,
            boolean stripDiscardForSolidHsr,
            VaryingLocationTable sharedVaryings
    ) {
        return preprocess(
                archive, entryFilePath, stage, activeDefines, Map.of(), null,
                null, inferPassKind(entryFilePath), stripDiscardForSolidHsr, -1.0f, sharedVaryings
        );
    }

    public static PreprocessResult preprocess(
            ShaderPackArchive archive,
            String entryFilePath,
            ShaderStage stage,
            Map<String, String> activeDefines,
            Map<String, OptionKind> optionKinds,
            IrisExpressionEvaluator customExprEval,
            String programDefine,
            PassKind passKind,
            boolean stripDiscardForSolidHsr,
            float alphaTestRef,
            VaryingLocationTable sharedVaryings
    ) {
        PreprocessedShader pre = IrisGlslPreprocessorEvaluator.preprocessShader(
                archive, entryFilePath, activeDefines, optionKinds, programDefine
        );
        return buildPreprocessResult(pre, stage, passKind, customExprEval, stripDiscardForSolidHsr, alphaTestRef, sharedVaryings);
    }

    public static PreprocessResult preprocessSource(
            ShaderPackArchive archive,
            String virtualPath,
            String rawSource,
            ShaderStage stage,
            Map<String, String> activeDefines,
            Map<String, OptionKind> optionKinds,
            IrisExpressionEvaluator customExprEval,
            String programDefine,
            PassKind passKind,
            boolean stripDiscardForSolidHsr,
            float alphaTestRef,
            VaryingLocationTable sharedVaryings
    ) {
        PreprocessedShader pre = IrisGlslPreprocessorEvaluator.preprocessShaderSource(
                archive, virtualPath, rawSource, activeDefines, optionKinds, programDefine
        );
        return buildPreprocessResult(pre, stage, passKind, customExprEval, stripDiscardForSolidHsr, alphaTestRef, sharedVaryings);
    }

    private static PreprocessResult buildPreprocessResult(
            PreprocessedShader pre,
            ShaderStage stage,
            PassKind passKind,
            IrisExpressionEvaluator customExprEval,
            boolean stripDiscardForSolidHsr,
            float alphaTestRef,
            VaryingLocationTable sharedVaryings
    ) {
        String expanded = pre.activeGlsl();
        ExtractedDirectives dirs = pre.directives();
        int[] renderTargets = dirs.renderTargets();
        int[] readColortex = extractColortexReads(expanded);
        boolean readsDepth = expanded.contains("depthtex");
        boolean usesDiscard = containsDiscard(expanded);
        boolean samplesNeighbors = detectNeighborSampling(expanded);

        if (stripDiscardForSolidHsr) {
            expanded = expanded.replaceAll("\\bdiscard\\s*;", "{}");
        }

        if (stage == ShaderStage.VERTEX && passKind == PassKind.GBUFFER_GENERAL) {
            expanded = "out vec2 _m_glintCoord;\nflat out vec4 _m_entityColor;\n" + expanded;
        } else if (stage == ShaderStage.VERTEX && passKind == PassKind.GBUFFER_DH) {
            expanded = "out vec3 _m_dhBlockPos;\nflat out uvec2 _m_dhTexId;\nout vec2 _m_dhModelUv;\n"
                    + "flat out uint _m_dhUsesModelUv;\n" + expanded;
        } else if (stage == ShaderStage.FRAGMENT) {
            if (GLINT_CALL_PATTERN.matcher(expanded).find()) {
                expanded = glintFunctions(passKind) + expanded;
            }
            if (passKind == PassKind.GBUFFER_DH && DH_TEXTURE_CALL_PATTERN.matcher(expanded).find()) {
                expanded = DH_TEXTURE_FUNCTIONS + expanded;
            }
            if (passKind == PassKind.GBUFFER_GENERAL && expanded.contains("entityColor")) {
                expanded = "flat in vec4 _m_entityColor;\n" + expanded;
            }
        }

        List<SamplerBindingSpec> samplerBindings = new ArrayList<>();
        String normalized = normalizeLegacyGlslForSpirv(
                expanded, stage, passKind, renderTargets, pre.finalMacros(),
                customExprEval, stripDiscardForSolidHsr, alphaTestRef, sharedVaryings, samplerBindings
        );
        return new PreprocessResult(
                normalized, renderTargets, readColortex, readsDepth, usesDiscard,
                samplesNeighbors, dirs, List.copyOf(samplerBindings),
                stage == ShaderStage.VERTEX && passKind == PassKind.GBUFFER_DH && !leavesFarTerrainInPlace(pre.activeGlsl())
        );
    }

    /**
     * True only for the one form known to be safe, Complementary's: the corner goes to the screen untouched, apart
     * from the sub-pixel anti-aliasing shift. Anything else counts as moving, which costs speed but never land.
     */
    private static boolean leavesFarTerrainInPlace(String glsl) {
        String code = COMMENT.matcher(glsl).replaceAll(" ").replaceAll("\\s+", " ").replaceAll(" ?([^\\w ]) ?", "$1");
        Matcher read = FAR_POSITION.matcher(code);
        if (!read.find()) return false;
        String corner = read.group(1);
        String rest = code.substring(read.end());
        String placed = "gl_Position=dhProjection*gbufferModelView*" + corner + ";";
        if (!rest.contains(placed)) return false;
        String others = code.substring(0, read.start()) + rest.replace(placed, "")
                .replace("gl_Position.xy=TAAJitter(gl_Position.xy,gl_Position.w);", "");
        String copies = rest.replace(placed, "").replaceAll("\\w+=" + corner + "\\.xyz;", "");
        return !others.contains("gl_Position") && !Pattern.compile("\\b" + corner + "\\b").matcher(copies).find();
    }

    /** Iris offers the shimmer of an enchanted item to packs through these two functions. */
    private static String glintFunctions(PassKind passKind) {
        if (passKind != PassKind.GBUFFER_GENERAL) {
            return "bool mc_hasGlint() { return false; }\nvec3 mc_sampleGlint() { return vec3(0.0); }\n";
        }
        return "uniform sampler2D glintTexture;\nin vec2 _m_glintCoord;\n"
                + "bool mc_hasGlint() { return " + GLINT_DRAW + "; }\n"
                + "vec3 mc_sampleGlint() { return _metality_TextureMatrix0[2][2] * texture(glintTexture, _m_glintCoord).rgb; }\n";
    }

    private static PassKind inferPassKind(String path) {
        String lower = path.toLowerCase();
        if (lower.contains("shadow.")) return PassKind.SHADOW;
        if (lower.contains("gbuffers_terrain") || lower.contains("gbuffers_water")
                || lower.contains("gbuffers_block") || lower.contains("gbuffers_damagedblock")) {
            return PassKind.GBUFFER_TERRAIN;
        }
        if (lower.contains("gbuffers_")) return PassKind.GBUFFER_GENERAL;
        return PassKind.FULLSCREEN;
    }

    private static String normalizeLegacyGlslForSpirv(
            String expanded,
            ShaderStage stage,
            PassKind passKind,
            int[] renderTargets,
            Map<String, String> finalMacros,
            IrisExpressionEvaluator customExprEval,
            boolean stripDiscardForSolidHsr,
            float alphaTestRef,
            VaryingLocationTable sharedVaryings,
            List<SamplerBindingSpec> outSamplers
    ) {
        StringBuilder body = new StringBuilder(expanded.length() + 1024);
        Set<Integer> fragDataIndices = new LinkedHashSet<>();
        List<String> initCallNames = new ArrayList<>();
        Set<String> declaredUniformVars = new HashSet<>(Arrays.asList(
                "projectionMatrix", "projectionMatrixInverse",
                "modelViewMatrix", "modelViewMatrixInverse",
                "normalMatrix", "chunkOffset"
        ));
        Set<String> declaredConstNames = new HashSet<>();
        Set<String> seenSamplers = new LinkedHashSet<>();
        Set<String> activeBodyMacros = new HashSet<>(Arrays.asList(
                "MC_VERSION", "MC_GL_VERSION", "MC_GLSL_VERSION", "MC_OS_MAC", "MC_VENDOR_APPLE",
                "MC_RENDER_QUALITY", "MC_SHADOW_QUALITY", "MC_HAND_DEPTH", "IS_IRIS", "IRIS_VERSION",
                "METALITY_APPLE_SILICON"
        ));
        Map<String, Integer> samplerNameToSlot = new LinkedHashMap<>();
        int nextSamplerSlot = 0;
        int initFnCounter = 0;
        boolean hasSamplerNamedTexture = false;

        // Seed only compile-time constant macros (numeric / boolean literals) for global const evaluation
        for (var e : finalMacros.entrySet()) {
            String v = e.getValue() != null ? e.getValue().trim() : "";
            if (!v.isEmpty() && (v.matches("[+-]?[0-9]+(?:\\.[0-9]*)?(?:[uUfF])?") || "true".equals(v) || "false".equals(v))) {
                declaredConstNames.add(e.getKey());
            }
        }

        Map<String, CustomUniformSlot> customSlots = customExprEval != null
                ? customExprEval.uniformSlots()
                : Map.of();

        int braceDepth = 0;
        String[] lines = expanded.split("\\R", -1);
        joinGlobalInitializers(lines);

        // Pass 0: strip unused sampler uniforms and assign priority slots (0..15 first)
        record DeclaredSampler(String rawName, String canonicalName, String uType, boolean isShadow, boolean is3D, boolean isInt) {}
        boolean[] isSamplerDeclLine = new boolean[lines.length];
        List<DeclaredSampler> declaredSamplers = new ArrayList<>();
        Set<String> declaredSamplerSeen = new HashSet<>();
        int scanDepth = 0;
        for (int li = 0; li < lines.length; ++li) {
            String t = lines[li].trim();
            if (scanDepth == 0 && !t.isEmpty()) {
                Matcher um = UNIFORM_DECL_PATTERN.matcher(t);
                if (um.matches() && !t.contains("layout(") && OPAQUE_TYPES.contains(um.group(1))) {
                    isSamplerDeclLine[li] = true;
                    String uType = um.group(1);
                    for (String part : splitCommaDeclarators(um.group(2))) {
                        ParsedDeclarator d = parseSingleDeclarator(part);
                        if (!d.name.isEmpty() && declaredSamplerSeen.add(d.name)) {
                            declaredSamplers.add(new DeclaredSampler(
                                    d.name,
                                    canonicalSamplerName(d.name),
                                    uType,
                                    uType.contains("Shadow"),
                                    uType.contains("3D"),
                                    uType.startsWith("i") || uType.startsWith("u")
                            ));
                        }
                    }
                }
            }
            for (int ci = 0; ci < lines[li].length(); ++ci) {
                char ch = lines[li].charAt(ci);
                if (ch == '{') ++scanDepth;
                else if (ch == '}' && scanDepth > 0) --scanDepth;
            }
        }
        Set<String> referencedIds = new HashSet<>();
        for (int li = 0; li < lines.length; ++li) {
            if (isSamplerDeclLine[li]) continue;
            String ln = lines[li];
            int len = ln.length();
            for (int idx = 0; idx < len; ) {
                char c = ln.charAt(idx);
                if (Character.isLetter(c) || c == '_') {
                    int end = idx + 1;
                    while (end < len && (Character.isLetterOrDigit(ln.charAt(end)) || ln.charAt(end) == '_')) {
                        ++end;
                    }
                    referencedIds.add(ln.substring(idx, end));
                    idx = end;
                } else {
                    ++idx;
                }
            }
        }
        Set<String> usedSamplerNames = new HashSet<>();
        List<DeclaredSampler> keptSamplers = new ArrayList<>();
        for (DeclaredSampler ds : declaredSamplers) {
            if (referencedIds.contains(ds.rawName())) {
                usedSamplerNames.add(ds.rawName());
                keptSamplers.add(ds);
            }
        }
        for (int tier = 0; tier <= 2; ++tier) {
            for (DeclaredSampler ds : keptSamplers) {
                if (samplerPriorityTier(ds.canonicalName()) != tier) continue;
                // Aliases share the backing texture but remain separate GLSL variables.
                // SPIRV-Cross emits one Metal resource argument per live variable.
                String key = ds.rawName();
                if (!samplerNameToSlot.containsKey(key)) {
                    int slot = nextSamplerSlot++;
                    samplerNameToSlot.put(key, slot);
                    outSamplers.add(new SamplerBindingSpec(
                            slot, ds.canonicalName(), ds.uType(), ds.isShadow(), ds.is3D(), ds.isInt()
                    ));
                }
            }
        }

        for (String rawLine : lines) {
            String trimmed = rawLine.trim();
            if (trimmed.isEmpty()) {
                body.append('\n');
                continue;
            }
            String rewritten = rawLine;

            if (braceDepth == 0) {
                if (trimmed.startsWith("#define ")) {
                    String rest = trimmed.substring("#define ".length()).trim();
                    int endId = 0;
                    while (endId < rest.length() && (Character.isLetterOrDigit(rest.charAt(endId)) || rest.charAt(endId) == '_')) {
                        ++endId;
                    }
                    String sym = rest.substring(0, endId);
                    boolean isFuncLike = endId < rest.length() && rest.charAt(endId) == '(';
                    if (!sym.isEmpty() && !isFuncLike && !activeBodyMacros.add(sym)) {
                        rewritten = "#undef " + sym + "\n" + rawLine;
                    }
                    body.append(rewritten).append('\n');
                    continue;
                }
                if (trimmed.startsWith("#undef ")) {
                    String sym = trimmed.substring("#undef ".length()).trim().split("\\s+")[0];
                    activeBodyMacros.remove(sym);
                    body.append(rewritten).append('\n');
                    continue;
                }
                // 1. Uniforms
                Matcher um = UNIFORM_DECL_PATTERN.matcher(trimmed);
                if (um.matches() && !trimmed.contains("layout(")) {
                    String uType = um.group(1);
                    String declListStr = um.group(2);
                    List<String> parts = splitCommaDeclarators(declListStr);
                    StringBuilder repl = new StringBuilder();
                    for (String part : parts) {
                        ParsedDeclarator d = parseSingleDeclarator(part);
                        if (d.name.isEmpty()) continue;
                        if (OPAQUE_TYPES.contains(uType)) {
                            if (!usedSamplerNames.contains(d.name)) {
                                repl.append("// unused sampler stripped: ").append(d.name).append('\n');
                                continue;
                            }
                            String key = d.name;
                            String declName = "texture".equals(d.name) ? "_metality_samp_texture" : d.name;
                            if ("texture".equals(d.name)) {
                                hasSamplerNamedTexture = true;
                            }
                            if (seenSamplers.add(d.name)) {
                                int slot = samplerNameToSlot.get(key);
                                repl.append("layout(binding = ").append(slot).append(") uniform ")
                                        .append(uType).append(' ').append(declName).append(d.arraySuffix).append(";\n");
                            }
                        } else {
                            if (declaredUniformVars.add(d.name)) {
                                String stdMacro = IrisUniformLayout.standardUniformMacro(d.name);
                                if (stdMacro != null) {
                                    String fn = "_m_uinit_" + (++initFnCounter);
                                    initCallNames.add("    " + fn + "();");
                                    String rhs = coerceUniformExpr(uType, d.name, stdMacro);
                                    repl.append(uType).append(' ').append(d.name).append(d.arraySuffix).append("; ")
                                            .append("void ").append(fn).append("() { ").append(d.name).append(" = ").append(rhs).append("; }\n");
                                } else if (customSlots.containsKey(d.name)) {
                                    String fn = "_m_uinit_" + (++initFnCounter);
                                    initCallNames.add("    " + fn + "();");
                                    var slot = customSlots.get(d.name);
                                    String cm = IrisUniformLayout.customUniformMacro(slot);
                                    String rhs = "bool".equals(uType) && "bool".equals(slot.glslType())
                                            ? cm : coerceUniformExpr(uType, d.name, cm);
                                    repl.append(uType).append(' ').append(d.name).append(d.arraySuffix).append("; ")
                                            .append("void ").append(fn).append("() { ").append(d.name).append(" = ").append(rhs).append("; }\n");
                                } else if (d.initializer != null) {
                                    if (referencesNonConst(d.initializer, declaredConstNames)) {
                                        String fn = "_m_uinit_" + (++initFnCounter);
                                        initCallNames.add("    " + fn + "();");
                                        repl.append(uType).append(' ').append(d.name).append(d.arraySuffix).append("; ")
                                                .append("void ").append(fn).append("() { ").append(d.name).append(" = ").append(d.initializer).append("; }\n");
                                    } else {
                                        repl.append(uType).append(' ').append(d.name).append(d.arraySuffix)
                                                .append(" = ").append(d.initializer).append(";\n");
                                    }
                                } else {
                                    if (!d.arraySuffix.isEmpty()) {
                                        repl.append(uType).append(' ').append(d.name).append(d.arraySuffix).append(";\n");
                                    } else {
                                        repl.append(uType).append(' ').append(d.name).append(" = ").append(zeroInitForType(uType)).append(";\n");
                                    }
                                }
                            } else {
                                repl.append("// duplicate uniform ignored: ").append(d.name).append('\n');
                            }
                        }
                    }
                    rewritten = repl.toString().stripTrailing();
                } else if (stage != ShaderStage.COMPUTE) {
                    // 2. Stage interface (attribute / varying / in / out), including multi-declarators like flat in vec3 a, b, c;
                    Matcher sm = STAGE_DECL_PATTERN.matcher(rawLine);
                    if (sm.matches() && !trimmed.contains("layout(")) {
                        String indent = sm.group(1);
                        String interp = sm.group(2) != null ? sm.group(2) + " " : "";
                        String dirKw = sm.group(3);
                        String type = sm.group(4);
                        String namesStr = sm.group(5);
                        List<String> parts = splitCommaDeclarators(namesStr);
                        StringBuilder repl = new StringBuilder();
                        for (String part : parts) {
                            ParsedDeclarator d = parseSingleDeclarator(part);
                            if (d.name.isEmpty()) continue;
                            if ("attribute".equals(dirKw)
                                    || ("in".equals(dirKw) && stage == ShaderStage.VERTEX)) {
                                // mc_Entity, mc_midTexCoord, at_tangent, at_midBlock, etc. are provided by our VS header
                                if (isKnownCustomAttr(d.name)) {
                                    repl.append(indent).append("// custom attr provided by Metality VS adapter: ").append(d.name).append('\n');
                                } else {
                                    int loc = 20 + Math.abs(d.name.hashCode() % 10);
                                    repl.append(indent).append("layout(location = ").append(loc).append(") ")
                                            .append(interp).append("in ").append(type).append(' ').append(d.name)
                                            .append(d.arraySuffix).append(";\n");
                                }
                            } else {
                                String newDir = "varying".equals(dirKw)
                                        ? ((stage == ShaderStage.VERTEX) ? "out" : "in")
                                        : dirKw;
                                int loc = sharedVaryings.locationFor(d.name, type);
                                String effInterp = interp;
                                if (stage == ShaderStage.VERTEX && "out".equals(newDir)) {
                                    sharedVaryings.recordVertexOutput(d.name, type, effInterp);
                                } else if (stage == ShaderStage.FRAGMENT && "in".equals(newDir)) {
                                    if (sharedVaryings.hasAnyVertexOutputs() && !sharedVaryings.hasVertexOutput(d.name)) {
                                        // Fragment expects a varying the vertex shader didn't write (happens when option branches differ) -> emit local variable zeroed instead of invalid input!
                                        repl.append(indent).append(type).append(' ').append(d.name).append(d.arraySuffix)
                                                .append(" = ").append(zeroInitForType(type)).append(";\n");
                                        continue;
                                    }
                                    // Match VS interpolation qualifier
                                    if (effInterp.isEmpty() && !sharedVaryings.vertexQual(d.name).isEmpty()) {
                                        effInterp = sharedVaryings.vertexQual(d.name);
                                    }
                                }
                                if (isIntType(type) && effInterp.isEmpty()) {
                                    effInterp = "flat ";
                                }
                                repl.append(indent).append("layout(location = ").append(loc).append(") ")
                                        .append(effInterp).append(newDir).append(' ').append(type).append(' ')
                                        .append(d.name).append(d.arraySuffix).append(";\n");
                            }
                        }
                        rewritten = repl.toString().stripTrailing();
                    } else {
                        // 3. Hoist non-constant single or multi-declarator global variable initializers cleanly via in-place init helpers
                        Matcher gm = TOPLEVEL_GLOBAL_INIT_PATTERN.matcher(rawLine);
                        if (gm.matches()) {
                            String indent = gm.group(1);
                            boolean isConst = gm.group(2) != null;
                            String type = gm.group(3);
                            String declList = gm.group(4);
                            List<String> gparts = splitCommaDeclarators(declList);
                            boolean looksLikeFunction = gparts.isEmpty() || gparts.get(0).indexOf('(') >= 0 && (gparts.get(0).indexOf('=') < 0 || gparts.get(0).indexOf('(') < gparts.get(0).indexOf('='));
                            if (!looksLikeFunction) {
                                List<ParsedDeclarator> parsed = new ArrayList<>(gparts.size());
                                boolean anyInit = false;
                                boolean anyNonConst = false;
                                for (String gp : gparts) {
                                    ParsedDeclarator d = parseSingleDeclarator(gp);
                                    if (!d.name.isEmpty()) {
                                        parsed.add(d);
                                        if (d.initializer != null) {
                                            anyInit = true;
                                            if (referencesNonConst(d.initializer, declaredConstNames)) {
                                                anyNonConst = true;
                                            }
                                        }
                                    }
                                }
                                if (anyInit && !anyNonConst && isConst) {
                                    for (ParsedDeclarator d : parsed) {
                                        declaredConstNames.add(d.name);
                                    }
                                } else if (anyInit && anyNonConst) {
                                    StringBuilder declOut = new StringBuilder();
                                    StringBuilder fnBody = new StringBuilder();
                                    for (ParsedDeclarator d : parsed) {
                                        declOut.append(indent).append(type).append(' ').append(d.name).append(d.arraySuffix).append(";\n");
                                        if (d.initializer != null) {
                                            fnBody.append(d.name).append(" = ").append(d.initializer).append("; ");
                                        }
                                    }
                                    String fn = "_m_ginit_" + (++initFnCounter);
                                    initCallNames.add("    " + fn + "();");
                                    declOut.append(indent).append("void ").append(fn).append("() { ").append(fnBody).append('}');
                                    rewritten = declOut.toString();
                                }
                            }
                        }
                    }
                }
            }

            if (stage == ShaderStage.FRAGMENT) {
                Matcher fm = FRAG_DATA_PATTERN.matcher(rewritten);
                if (fm.find()) {
                    StringBuilder fb = new StringBuilder();
                    do {
                        int idx = Integer.parseInt(fm.group(1));
                        if (idx >= 8) {
                            // Metal supports max 8 color attachments; route >=8 safely to scratch sink
                            fm.appendReplacement(fb, "_metality_discardOut");
                        } else {
                            fragDataIndices.add(idx);
                            fm.appendReplacement(fb, "_metality_fragData_" + idx);
                        }
                    } while (fm.find());
                    fm.appendTail(fb);
                    rewritten = fb.toString();
                }
            }

            body.append(rewritten).append('\n');

            // Update braceDepth tracking (comments already stripped by IrisGlslPreprocessorEvaluator!)
            for (int i = 0; i < rawLine.length(); ++i) {
                char c = rawLine.charAt(i);
                if (c == '{') ++braceDepth;
                else if (c == '}' && braceDepth > 0) --braceDepth;
            }
        }

        String finalBody = body.toString();
        if (hasSamplerNamedTexture) {
            finalBody = finalBody.replaceAll("(?<![A-Za-z0-9_.])texture\\b(?!\\s*\\()", "_metality_samp_texture");
        }
        // Vulkan GLSL reserves bare `sampler` keyword; legacy GLSL uses it as parameter/variable name
        finalBody = finalBody.replaceAll("(?<![A-Za-z0-9_.])sampler\\b", "_metality_arg_sampler");
        finalBody = renameShadowedGlsl450Builtins(finalBody);
        finalBody = LEGACY_GL_BUILTINS_PATTERN.matcher(finalBody).replaceAll("_metality_$1");
        finalBody = LEGACY_CUSTOM_ATTRS_PATTERN.matcher(finalBody).replaceAll("_metality_$1");
        finalBody = finalBody.replaceAll("\\bgl_Fog\\.color\\b", "_metality_FogColor4()");
        finalBody = finalBody.replaceAll("\\bgl_Fog\\.start\\b", "(_m_fogCol_fogStart.w)");
        finalBody = finalBody.replaceAll("\\bgl_Fog\\.end\\b", "(_m_fogParams.x)");
        finalBody = finalBody.replaceAll("\\bgl_Fog\\.density\\b", "(_m_fogParams.y)");
        finalBody = finalBody.replaceAll("\\bgl_Fog\\.scale\\b", "(1.0 / max(_m_fogParams.x - _m_fogCol_fogStart.w, 1e-4))");
        finalBody = finalBody.replaceAll("\\bgl_FogCoord\\b", "0.0");

        // Build clean GLSL 450 header
        StringBuilder header = new StringBuilder(4096);
        header.append("#version 450\n");
        header.append("#extension GL_GOOGLE_include_directive : enable\n");

        // Emit platform / Iris value constants (user & shader macros are already evaluated & emitted inside finalBody)
        header.append("#define MC_VERSION ").append(IrisGlslPreprocessorEvaluator.MC_VERSION).append('\n');
        header.append("#define MC_GL_VERSION 41\n");
        header.append("#define MC_GLSL_VERSION 410\n");
        header.append("#define MC_OS_MAC 1\n");
        header.append("#define MC_VENDOR_APPLE 1\n");
        header.append("#define MC_RENDER_QUALITY 1.0\n");
        header.append("#define MC_SHADOW_QUALITY 1.0\n");
        header.append("#define MC_HAND_DEPTH 0.125\n");
        header.append("#define IS_IRIS 1\n");
        header.append("#define IRIS_VERSION ").append(IrisGlslPreprocessorEvaluator.IRIS_VERSION).append('\n');
        header.append("#define METALITY_APPLE_SILICON 1\n");
        for (var e : finalMacros.entrySet()) {
            String k = e.getKey();
            // Material IDs occur in GLSL expressions as well as preprocessor conditions.
            if (k != null && (k.startsWith("MC_RENDER_STAGE_")
                    || (k.startsWith("DH_BLOCK_") && finalBody.contains(k)))) {
                header.append("#ifndef ").append(k).append("\n#define ").append(k).append(' ').append(e.getValue()).append("\n#endif\n");
            }
        }

        header.append("#ifndef METALITY_COMPAT_MACROS\n");
        header.append("#define METALITY_COMPAT_MACROS 1\n");
        header.append("vec4 _metality_shadow2D(sampler2DShadow s, vec3 c) { return vec4(texture(s, c)); }\n");
        header.append("vec4 _metality_shadow2D(sampler2D s, vec3 c) { return vec4(step(c.z, texture(s, c.xy).r)); }\n");
        header.append("vec4 _metality_shadow2DLod(sampler2DShadow s, vec3 c, float l) { return vec4(textureLod(s, c, l)); }\n");
        header.append("vec4 _metality_shadow2DLod(sampler2D s, vec3 c, float l) { return vec4(step(c.z, textureLod(s, c.xy, l).r)); }\n");
        header.append("#define texture2D texture\n");
        header.append("#define texture2DLod textureLod\n");
        header.append("#define texture2DLodARB textureLod\n");
        header.append("#define texture2DProj textureProj\n");
        header.append("#define texture2DProjLod textureProjLod\n");
        header.append("#define texture2DGrad textureGrad\n");
        header.append("#define texture2DGradARB textureGrad\n");
        header.append("#define texture2DProjGradARB textureProjGrad\n");
        header.append("#define texelFetch2D texelFetch\n");
        header.append("#define textureSize2D textureSize\n");
        header.append("#define texture3D texture\n");
        header.append("#define textureCube texture\n");
        header.append("#define textureCubeLod textureLod\n");
        header.append("#define shadow2D _metality_shadow2D\n");
        header.append("#define shadow2DLod _metality_shadow2DLod\n");
        header.append("#endif\n");

        // Canonical UBOs at binding 0 and 1
        header.append(IrisUniformLayout.emitCanonicalUboDeclarations(true));

        // Always ensure chunkFade / core compatibility helpers exist (populated at entry of main())
        header.append("#define gl_TextureMatrix _metality_TexMats\n");
        header.append("mat4 _metality_TexMats[8];\n");
        header.append("#define _metality_TextureMatrix _metality_TexMats\n");
        header.append("#define _metality_NormalMatrix mat3(_metality_ModelViewMatrix)\n");
        if (passKind != PassKind.GBUFFER_GENERAL) {
            header.append("#define _m_entityColor _metality_EntityColor\n");
        }
        header.append("vec4 _metality_FogColor4() { return vec4(_m_fogCol_fogStart.rgb, 1.0); }\n");

        // Seed Iris 1.6+ implicit globals so shaders using them without `uniform` declarations compile cleanly
        header.append("mat4 projectionMatrix;\n");
        header.append("mat4 projectionMatrixInverse;\n");
        header.append("mat4 modelViewMatrix;\n");
        header.append("mat4 modelViewMatrixInverse;\n");
        header.append("mat3 normalMatrix;\n");
        header.append("vec3 chunkOffset;\n");
        header.append("void _m_uinit_0() {\n");
        header.append("    projectionMatrix = _metality_ProjectionMatrix;\n");
        header.append("    projectionMatrixInverse = _metality_ProjectionMatrixInverse;\n");
        header.append("    modelViewMatrix = _metality_ModelViewMatrix;\n");
        header.append("    modelViewMatrixInverse = _metality_ModelViewMatrixInverse;\n");
        header.append("    normalMatrix = mat3(_metality_ModelViewMatrix);\n");
        header.append("    chunkOffset = _metality_ChunkOffsetAndAlphaRef.xyz;\n");
        header.append("}\n");

        // Inject stage-specific vertex/fragment glue & init helpers into void main()
        if (stage == ShaderStage.VERTEX) {
            emitVertexStageAdapter(header, passKind);
            finalBody = injectIntoMainAndPost(finalBody, initCallNames,
                    vertexPrologue(passKind),
                    (passKind != PassKind.FULLSCREEN) ? "\n    gl_Position.z = gl_Position.z * 0.5 + gl_Position.w * 0.5;\n"
                            + "    if (_m_fmt == 14u) gl_Position = vec4(_m_skyTriangle, 1.0, 1.0);\n" : "");
        } else if (stage == ShaderStage.FRAGMENT) {
            Map<Integer, Integer> rtLoc = new HashMap<>();
            for (int i = 0; i < renderTargets.length; ++i) {
                rtLoc.put(i, i);
            }
            for (int idx : fragDataIndices) {
                int outLoc = rtLoc.getOrDefault(idx, idx);
                header.append("layout(location = ").append(outLoc).append(") out vec4 _metality_fragData_").append(idx).append(";\n");
            }
            if (finalBody.contains("_metality_FragColor")) {
                int loc = fragDataIndices.isEmpty() ? 0 : 0;
                if (!fragDataIndices.contains(0)) {
                    header.append("layout(location = ").append(loc).append(") out vec4 _metality_FragColor;\n");
                } else {
                    header.append("#define _metality_FragColor _metality_fragData_0\n");
                }
            }
            if (finalBody.contains("_metality_discardOut")) {
                header.append("vec4 _metality_discardOut;\n");
            }
            String alphaEpilogue = (!stripDiscardForSolidHsr && alphaTestRef >= 0.0f && fragDataIndices.contains(0))
                    ? ("\n    if (_metality_fragData_0.a <= max(" + alphaTestRef
                            + ", _metality_ChunkOffsetAndAlphaRef.w)) { discard; }\n")
                    : "";
            finalBody = injectIntoMainAndPost(finalBody, initCallNames, List.of(), alphaEpilogue);
        }

        header.append(finalBody);
        return header.toString();
    }

    private static void emitVertexStageAdapter(StringBuilder header, PassKind passKind) {
        header.append("vec4 _metality_Vertex;\n");
        header.append("vec4 _metality_Color;\n");
        header.append("vec3 _metality_Normal;\n");
        header.append("vec4 _metality_MultiTexCoord0;\n");
        header.append("vec4 _metality_MultiTexCoord1;\n");
        header.append("vec4 _metality_mc_Entity;\n");
        header.append("vec4 _metality_mc_midTexCoord;\n");
        header.append("vec4 _metality_at_tangent;\n");
        header.append("vec4 _metality_at_midBlock;\n");
        header.append("vec3 vaPosition;\n");
        header.append("vec3 vaNormal;\n");
        header.append("vec4 vaColor;\n");
        header.append("vec2 vaUV0;\n");
        header.append("ivec2 vaUV2;\n");
        header.append("vec4 ftransform() { return _metality_ModelViewProjectionMatrix * _metality_Vertex; }\n");

        if (passKind != PassKind.FULLSCREEN) {
            header.append("layout(std430, binding = 20) readonly buffer _MetalityVbo0 { uint _vboWords[]; };\n");
            header.append("layout(std430, binding = 21) readonly buffer _MetalityInst1 { uint _instWords[]; };\n");
            header.append("layout(std430, binding = 18) readonly buffer _MetalityBlockGrid { uint _gridWords[]; };\n");
            header.append("vec4 _m_u8x4(uint p) { return vec4(float(p & 255u), float((p >> 8) & 255u), float((p >> 16) & 255u), float((p >> 24) & 255u)) / 255.0; }\n");
            header.append("vec3 _m_s8x3(uint p) {\n");
            header.append("    ivec3 s = ivec3(int(p << 24) >> 24, int(p << 16) >> 24, int(p << 8) >> 24);\n");
            header.append("    return vec3(s) / 127.0;\n");
            header.append("}\n");
            header.append("vec2 _m_s16x2(uint p) {\n");
            header.append("    int lo = (int(p << 16) >> 16);\n");
            header.append("    int hi = (int(p) >> 16);\n");
            header.append("    return vec2(float(lo), float(hi));\n");
            header.append("}\n");
            header.append("vec3 _m_f3(uint w) { return vec3(uintBitsToFloat(_vboWords[w]), uintBitsToFloat(_vboWords[w + 1u]), uintBitsToFloat(_vboWords[w + 2u])); }\n");
            header.append("vec2 _m_f2(uint w) { return vec2(uintBitsToFloat(_vboWords[w]), uintBitsToFloat(_vboWords[w + 1u])); }\n");
            header.append("bool _m_holdsWater = false;\n");
            header.append("int _m_lookupBlockId(vec3 worldPos) {\n");
            header.append("    if (_m_voxelGridInfo.w == 0) return -1;\n");
            header.append("    ivec3 rel = ivec3(floor(worldPos)) - _m_voxelGridInfo.xyz;\n");
            header.append("    if (any(lessThan(rel, ivec3(0))) || any(greaterThanEqual(rel, ivec3(256, 128, 256)))) return -1;\n");
            header.append("    uint idx = uint((rel.y * 256 + rel.z) * 256 + rel.x);\n");
            header.append("    uint word = _gridWords[idx >> 1u];\n");
            header.append("    uint id16 = ((idx & 1u) != 0u) ? (word >> 16u) : (word & 0xFFFFu);\n");
            // The top bit marks a block that also holds water, such as wet stairs.
            header.append("    _m_holdsWater = (id16 & 0x8000u) != 0u;\n");
            header.append("    id16 &= 0x7FFFu;\n");
            header.append("    return (id16 == 0u) ? -1 : int(id16);\n");
            header.append("}\n");
        }
        if (passKind == PassKind.GBUFFER_DH) {
            // Iris DHTerrainTransformer: dhMaterialId is a global set from the LOD vertex.
            header.append("int dhMaterialId;\n");
            header.append("vec3 _m_dhOctNormal(uvec2 packedNormal) {\n");
            header.append("    vec2 oct = vec2(packedNormal) * (2.0 / 255.0) - 1.0;\n");
            header.append("    vec3 n = vec3(oct, 1.0 - abs(oct.x) - abs(oct.y));\n");
            header.append("    if (n.z < 0.0) n.xy = (1.0 - abs(oct.yx)) * (2.0 * step(vec2(0.0), oct) - 1.0);\n");
            header.append("    return normalize(n);\n");
            header.append("}\n");
            header.append("vec3 _m_dhNormal(uint i) {\n");
            header.append("    const vec3 n[6] = vec3[](vec3(0, -1, 0), vec3(0, 1, 0), vec3(0, 0, -1), vec3(0, 0, 1), vec3(-1, 0, 0), vec3(1, 0, 0));\n");
            header.append("    return n[min(i, 5u)];\n");
            header.append("}\n");
        }
    }

    /**
     * Decodes Distant Horizons' POS_META_COLOR_MATERIAL_NORMAL_TEXTURE_OFFSET vertex (24 bytes, six words) exactly
     * as Iris 1.12.5 does in DHTerrainTransformer._vert_init: 16-bit position plus 256ths, wrap above 32767,
     * a 0.01 micro offset, packed or indexed normal, the material, and light nibbles. Light becomes vanilla
     * lightmap units (16 per level) so the lightmap texture matrix gives Iris's (n + 0.5) / 16. The draw's
     * chunk offset carries DH's modelOffset (the LOD's corner minus the camera).
     */
    private static List<String> dhVertexPrologue() {
        return List.of(
                "    vec2 _m_skyTriangle = vec2(0.0);",
                "    uint _m_fmt = 15u;",
                "    uint _m_w = uint(gl_VertexID) * 6u;",
                "    uint _m_p0 = _vboWords[_m_w];",
                "    uint _m_p1 = _vboWords[_m_w + 1u];",
                "    uvec3 _m_vpos = uvec3(_m_p0 & 0xFFFFu, _m_p0 >> 16u, _m_p1 & 0xFFFFu);",
                "    uint _m_meta = _m_p1 >> 16u;",
                "    uvec4 _m_extra = (uvec4(_vboWords[_m_w + 3u]) >> uvec4(0u, 8u, 16u, 24u)) & 255u;",
                "    uvec4 _m_offs = (uvec4(_vboWords[_m_w + 4u]) >> uvec4(0u, 8u, 16u, 24u)) & 255u;",
                "    uvec4 _m_uvn = (uvec4(_vboWords[_m_w + 5u]) >> uvec4(0u, 8u, 16u, 24u)) & 255u;",
                "    uint _m_micro = (_m_meta & 0xFF00u) >> 8u;",
                "    vec3 _m_microOff = vec3(",
                "            (_m_micro & 1u) != 0u ? ((_m_micro & 2u) != 0u ? -0.01 : 0.01) : 0.0,",
                "            (_m_micro & 4u) != 0u ? ((_m_micro & 8u) != 0u ? -0.01 : 0.01) : 0.0,",
                "            (_m_micro & 16u) != 0u ? ((_m_micro & 32u) != 0u ? -0.01 : 0.01) : 0.0);",
                "    uint _m_lights = _m_meta & 255u;",
                "    vec3 _m_pos = vec3(_m_vpos) + vec3(_m_offs.xyz) / 256.0;",
                "    if ((_m_offs.w & 1u) != 0u) _m_pos -= vec3(greaterThan(_m_vpos, uvec3(32767u))) * 65536.0;",
                "    vec3 _m_nrm = ((_m_offs.w & 1u) != 0u && _m_micro == 0u) ? _m_dhOctNormal(_m_uvn.zw) : _m_dhNormal(_m_extra.y);",
                "    _m_dhBlockPos = _m_pos;",
                "    _m_dhTexId = uvec2(_m_extra.z | (_m_extra.w << 8u), _m_extra.y);",
                "    _m_dhModelUv = vec2(_m_uvn.xy) / 255.0;",
                "    _m_dhUsesModelUv = _m_offs.w & 1u;",
                "    _m_pos += _m_microOff + _metality_ChunkOffsetAndAlphaRef.xyz;",
                "    dhMaterialId = int(_m_extra.x);",
                "    vec2 _m_uv2 = vec2(float(_m_lights >> 4u), float(_m_lights & 15u)) * 16.0;",
                "    vec4 _m_col = _m_u8x4(_vboWords[_m_w + 2u]);",
                "    vec3 _m_tRef = (abs(_m_nrm.y) < 0.99) ? vec3(0.0, 1.0, 0.0) : vec3(1.0, 0.0, 0.0);",
                "    _metality_Vertex = vec4(_m_pos, 1.0);",
                "    _metality_Color = _m_col;",
                "    _metality_Normal = _m_nrm;",
                "    _metality_MultiTexCoord0 = vec4(0.0, 0.0, 0.0, 1.0);",
                "    _metality_MultiTexCoord1 = vec4(_m_uv2, 0.0, 1.0);",
                "    _metality_mc_midTexCoord = vec4(0.0, 0.0, 0.0, 1.0);",
                "    _metality_at_tangent = vec4(normalize(cross(_m_tRef, _m_nrm)), 1.0);",
                "    _metality_mc_Entity = vec4(-1.0, 0.0, 0.0, 0.0);",
                "    _metality_at_midBlock = vec4(0.0);",
                "    vaPosition = _m_pos;",
                "    vaNormal = _m_nrm;",
                "    vaColor = _m_col;",
                "    vaUV0 = vec2(0.0);",
                "    vaUV2 = ivec2(_m_uv2);"
        );
    }

    // The declaration rewriter is line-based, but GLSL global expressions may span
    // lines. Keep dependent initializers in source order after uniform assignment.
    private static void joinGlobalInitializers(String[] lines) {
        int depth = 0;
        for (int i = 0; i < lines.length; ++i) {
            String line = lines[i];
            if (line.stripLeading().startsWith("#")) continue;
            if (depth == 0 && line.contains("=") && !line.contains(";") && !line.contains("{")
                    && TOPLEVEL_GLOBAL_INIT_PATTERN.matcher(line + ";").matches()) {
                StringBuilder statement = new StringBuilder(line);
                for (int j = i + 1; j < lines.length; ++j) {
                    String next = lines[j].strip();
                    if (next.startsWith("#") || next.contains("{") || next.contains("}")) break;
                    if (next.isEmpty() || next.startsWith("//")) continue;
                    statement.append(' ').append(next);
                    if (next.contains(";")) {
                        if (next.indexOf(';') == next.length() - 1) {
                            lines[i] = statement.toString();
                            for (int k = i + 1; k <= j; ++k) lines[k] = "";
                        }
                        break;
                    }
                }
            }
            for (int k = 0; k < line.length(); ++k) {
                if (line.charAt(k) == '{') ++depth;
                if (line.charAt(k) == '}') --depth;
            }
        }
    }

    private static List<String> vertexPrologue(PassKind passKind) {
        if (passKind == PassKind.GBUFFER_DH) return dhVertexPrologue();
        List<String> lines = buildVertexMainPrologue(passKind);
        if (passKind != PassKind.GBUFFER_GENERAL) return lines;
        lines = new ArrayList<>(lines);
        lines.add("    _m_glintCoord = (_metality_TextureMatrix0 * vec4((_metality_DrawMeta.w & "
                + IrisUniformLayout.DRAW_GLINT_SPECIAL + ") != 0 ? _m_f2(_m_w + 8u) : _m_uv0, 0.0, 1.0)).xy;");
        // Vanilla's overlay table: rows below 8 tint red (hurt), the others whiten by column (a creeper about to explode).
        lines.add("    _m_entityColor = _metality_EntityColor;");
        lines.add("    if (_m_fmt == 2u) {");
        lines.add("        vec2 _m_uv1 = _m_s16x2(_vboWords[_m_w + 6u]);");
        lines.add("        _m_entityColor = _m_uv1.y < 8.0 ? vec4(1.0, 0.0, 0.0, 77.0 / 255.0) : vec4(1.0, 1.0, 1.0, _m_uv1.x * 0.05);");
        lines.add("        if (_m_entityColor.a == 0.0) _m_entityColor.rgb = vec3(0.0);");
        lines.add("    }");
        return lines;
    }

    private static List<String> buildVertexMainPrologue(PassKind passKind) {
        if (passKind == PassKind.FULLSCREEN) {
            return List.of(
                    "    vec2 _m_fsPos = vec2((gl_VertexID == 1) ? 3.0 : -1.0, (gl_VertexID == 2) ? 3.0 : -1.0);",
                    "    _metality_Vertex = vec4(_m_fsPos, 0.0, 1.0);",
                    "    _metality_Color = vec4(1.0);",
                    "    _metality_Normal = vec3(0.0, 0.0, 1.0);",
                    "    _metality_MultiTexCoord0 = vec4(_m_fsPos * 0.5 + 0.5, 0.0, 1.0);",
                    "    _metality_MultiTexCoord1 = vec4(240.0, 240.0, 0.0, 1.0);",
                    "    _metality_mc_Entity = vec4(-1.0, 0.0, 0.0, 0.0);",
                    "    _metality_mc_midTexCoord = _metality_MultiTexCoord0;",
                    "    _metality_at_tangent = vec4(1.0, 0.0, 0.0, 1.0);",
                    "    _metality_at_midBlock = vec4(0.0);",
                    "    vaPosition = vec3(_m_fsPos, 0.0);",
                    "    vaNormal = _metality_Normal;",
                    "    vaColor = _metality_Color;",
                    "    vaUV0 = _metality_MultiTexCoord0.xy;",
                    "    vaUV2 = ivec2(_metality_MultiTexCoord1.xy);"
            );
        }
        return List.of(
                "    vec2 _m_skyTriangle = vec2(gl_VertexID == 1 ? 3.0 : -1.0, gl_VertexID == 2 ? 3.0 : -1.0);",
                "    uint _m_fmt = uint(_metality_DrawMeta.w) & 0xFFu;",
                "    uint _m_strideW = (uint(_metality_DrawMeta.w) >> 8u) & 0xFFu;",
                "    if (_m_strideW == 0u && _m_fmt != 13u) _m_strideW = 7u;",
                "    uint _m_w = uint(gl_VertexID) * _m_strideW;",
                "    vec3 _m_pos = (_m_fmt == 13u || _m_fmt == 14u) ? vec3(0.0) : _m_f3(_m_w);",
                "    vec4 _m_col = vec4(1.0);",
                "    vec2 _m_uv0 = vec2(0.0);",
                "    vec2 _m_uv2 = vec2(240.0, 240.0);",
                "    float _m_emission = 0.0;",
                "    vec3 _m_nrm = vec3(0.0, 1.0, 0.0);",
                "    vec4 _m_midUv = vec4(0.0);",
                "    vec4 _m_tan = vec4(1.0, 0.0, 0.0, 1.0);",
                "    vec3 _m_quadCenterLocal = _m_pos;",
                "    if (_m_fmt == 1u || _m_fmt == 8u || _m_fmt == 13u) {",
                "        vec3 _p0, _p1, _p2, _p3;",
                "        vec2 _t0, _t1, _t2, _t3;",
                "        uint _m_ib = uint(gl_InstanceID) * (_m_fmt == 13u ? _m_strideW : 4u);",
                "        if (_m_fmt == 13u) {",
                "            // Section offsets count RGBA32_UINT texels. A face and each baked corner span two texels.",
                "            uint _m_face = 4u * _instWords[_m_ib + 4u] + 8u * (uint(gl_VertexID) >> 2u);",
                "            uint _m_corner = uint(gl_VertexID) & 3u;",
                "            uint _m_baked = 4u * _instWords[_m_ib + 5u] + 32u * _vboWords[_m_face + 5u];",
                "            uint _m_vertex = _m_baked + 8u * _m_corner;",
                "            uint _m_xyz = _vboWords[_m_face];",
                "            _m_emission = float((_m_xyz >> 24u) & 15u);",
                "            ivec3 _m_packed = ivec3(uvec3(_m_xyz, _m_xyz >> 8u, _m_xyz >> 16u) & 255u);",
                "            ivec3 _m_cell = _m_packed / 15;",
                "            ivec3 _m_offset = _m_packed - 7 - _m_cell * 15;",
                "            vec3 _m_base = vec3(_m_cell) + vec3(_m_offset) / 15.0;",
                // SectionBufferBuilder rounds model offsets to fifteenths of a block.
                // Recover the extra precision only for a displaced base that agrees
                // with the world's horizontal block offset function on every axis.
                // Compare whole numbers: fast maths can make 15.0 / 15.0 differ from 1.0.
                "            if (any(notEqual(_m_offset, ivec3(0)))) {",
                "                uvec2 _m_xz = uvec2(_instWords[_m_ib], _instWords[_m_ib + 2u]) + uvec2(_m_cell.xz);",
                "                uint _m_h = (_m_xz.x * 3129871u) ^ (_m_xz.y * 116129781u);",
                "                _m_h = (_m_h * _m_h * 42317861u + _m_h * 11u) >> 16u;",
                "                vec3 _m_jitter = vec3(uvec3(_m_h, _m_h >> 4u, _m_h >> 8u) & 15u) / 15.0;",
                "                _m_jitter.xz = (_m_jitter.xz - 0.5) * 0.5;",
                "                _m_jitter.y = (_m_offset.y == 0) ? 0.0 : (_m_jitter.y - 1.0) * 0.2;",
                "                if (all(equal(ivec3(round(_m_jitter * 15.0)), _m_offset))) {",
                "                    _m_base = vec3(_m_cell) + _m_jitter;",
                "                }",
                "            }",
                "            _m_pos = _m_base + _m_f3(_m_vertex);",
                "            _m_uv0 = _m_f2(_m_vertex + 3u);",
                "            uint _m_light = _vboWords[_m_face + 3u + (_m_corner >> 1u)] >> (16u * (_m_corner & 1u));",
                "            _m_uv2 = vec2(_m_light & 255u, (_m_light >> 8u) & 255u);",
                "            float _m_ao = _m_u8x4(_vboWords[_m_face + 2u])[_m_corner];",
                "            _m_col = vec4(_m_u8x4(_vboWords[_m_face + 1u]).yzw, _m_ao);",
                "            _p0 = _m_base + _m_f3(_m_baked);",
                "            _p1 = _m_base + _m_f3(_m_baked + 8u);",
                "            _p2 = _m_base + _m_f3(_m_baked + 16u);",
                "            _p3 = _m_base + _m_f3(_m_baked + 24u);",
                "            _t0 = _m_f2(_m_baked + 3u);",
                "            _t1 = _m_f2(_m_baked + 11u);",
                "            _t2 = _m_f2(_m_baked + 19u);",
                "            _t3 = _m_f2(_m_baked + 27u);",
                "        } else {",
                "            _m_col = _m_u8x4(_vboWords[_m_w + 3u]);",
                "            _m_uv0 = _m_f2(_m_w + 4u);",
                "            _m_uv2 = _m_s16x2(_vboWords[_m_w + 6u]);",
                "            uint _m_bvMod4 = (uint(_metality_DrawMeta.w) >> 18u) & 3u;",
                "            uint _m_qb = (((uint(gl_VertexID) - _m_bvMod4) & ~3u) + _m_bvMod4) * _m_strideW;",
                "            _p0 = _m_f3(_m_qb);",
                "            _p1 = _m_f3(_m_qb + _m_strideW);",
                "            _p2 = _m_f3(_m_qb + _m_strideW * 2u);",
                "            _p3 = _m_f3(_m_qb + _m_strideW * 3u);",
                "            _t0 = _m_f2(_m_qb + 4u);",
                "            _t1 = _m_f2(_m_qb + _m_strideW + 4u);",
                "            _t2 = _m_f2(_m_qb + _m_strideW * 2u + 4u);",
                "            _t3 = _m_f2(_m_qb + _m_strideW * 3u + 4u);",
                "        }",
                "        _m_midUv = vec4(0.25 * (_t0 + _t1 + _t2 + _t3), 0.0, 1.0);",
                // Iris/Sodium on macOS samples one sixteenth of a texel inside each
                // terrain corner. Work in texel space since our atlas can be wider.
                // Keep the original midpoint and tangent inputs for material lookup.
                passKind == PassKind.GBUFFER_TERRAIN || passKind == PassKind.SHADOW
                        ? """
                            if (_m_fmt == 1u || _m_fmt == 13u) {
                                vec2 _m_grid = max(_m_extraFloat0.zw, vec2(1.0)) * 16.0;
                                vec2 _m_dir = sign(_m_midUv.xy - _m_uv0);
                                vec2 _m_inset = (floor(_m_uv0 * _m_grid + 0.5) + _m_dir) / _m_grid;
                                _m_uv0 = clamp(_m_inset, min(_m_uv0, _m_midUv.xy), max(_m_uv0, _m_midUv.xy));
                            }
                            """
                        : "",
                "        _m_quadCenterLocal = 0.25 * (_p0 + _p1 + _p2 + _p3);",
                "        vec3 _e1 = _p1 - _p0; vec3 _e2 = _p2 - _p0;",
                "        vec3 _cr = cross(_e1, _e2);",
                "        float _cl = length(_cr);",
                "        if (_cl > 1e-6) _m_nrm = _cr / _cl;",
                "        vec2 _d1 = _t1 - _t0; vec2 _d2 = _t2 - _t0;",
                "        float _det = _d1.x * _d2.y - _d2.x * _d1.y;",
                "        if (abs(_det) > 1e-8) {",
                "            float _id = 1.0 / _det;",
                "            vec3 _tv = normalize((_e1 * _d2.y - _e2 * _d1.y) * _id);",
                "            vec3 _bv = normalize((_e2 * _d1.x - _e1 * _d2.x) * _id);",
                "            float _hand = (dot(cross(_tv, _m_nrm), _bv) < 0.0) ? -1.0 : 1.0;",
                "            _m_tan = vec4(_tv, _hand);",
                "        } else {",
                "            vec3 _tRef = (abs(_m_nrm.y) < 0.99) ? vec3(0.0, 1.0, 0.0) : vec3(1.0, 0.0, 0.0);",
                "            _m_tan = vec4(normalize(cross(_tRef, _m_nrm)), 1.0);",
                "        }",
                "        if (_m_fmt == 13u || (uint(_metality_DrawMeta.w) & 0x10000u) != 0u) {",
                "            ivec3 _m_cpos = ivec3(int(_instWords[_m_ib]), int(_instWords[_m_ib + 1u]), int(_instWords[_m_ib + 2u]));",
                "            vec3 _m_coff = vec3(_m_cpos - _m_camInt.xyz) - _m_camFract_rainF.xyz;",
                "            _m_pos += _m_coff;",
                "            _m_quadCenterLocal += _m_coff;",
                "        } else {",
                "            _m_pos += _metality_ChunkOffsetAndAlphaRef.xyz;",
                "            _m_quadCenterLocal += _metality_ChunkOffsetAndAlphaRef.xyz;",
                "        }",
                "    } else if (_m_fmt == 2u) {",
                "        _m_col = _m_u8x4(_vboWords[_m_w + 3u]) * _metality_ColorModulator;",
                "        _m_uv0 = _m_f2(_m_w + 4u);",
                "        _m_uv2 = _m_s16x2(_vboWords[_m_w + 7u]);",
                "        vec3 _en = _m_s8x3(_vboWords[_m_w + _m_strideW - 1u]);",
                "        _m_nrm = (dot(_en, _en) > 1e-6) ? normalize(_en) : vec3(0.0, 1.0, 0.0);",
                "        vec3 _etRef = (abs(_m_nrm.y) < 0.99) ? vec3(0.0, 1.0, 0.0) : vec3(1.0, 0.0, 0.0);",
                "        _m_tan = vec4(normalize(cross(_etRef, _m_nrm)), 1.0);",
                "        _m_midUv = vec4(_m_uv0, 0.0, 1.0);",
                "    } else if (_m_fmt == 3u || _m_fmt == 9u || _m_fmt == 10u) {",
                "        _m_uv0 = _m_f2(_m_w + 3u);",
                "        if (_m_fmt == 10u) { _m_col = _m_u8x4(_vboWords[_m_w + 5u]); _m_nrm = normalize(_m_s8x3(_vboWords[_m_w + 6u])); }",
                "        else if (_m_fmt == 3u) { _m_col = _m_u8x4(_vboWords[_m_w + 5u]); _m_uv2 = _m_s16x2(_vboWords[_m_w + 6u]); }",
                "        else { _m_uv2 = _m_s16x2(_vboWords[_m_w + 5u]); _m_col = _m_u8x4(_vboWords[_m_w + 6u]); }",
                "        _m_col *= _metality_ColorModulator;",
                "        _m_midUv = vec4(_m_uv0, 0.0, 1.0);",
                "    } else if (_m_fmt == 4u) {",
                "        _m_col = _metality_ColorModulator;",
                "    } else if (_m_fmt == 5u || _m_fmt == 11u || _m_fmt == 12u) {",
                "        _m_col = _m_u8x4(_vboWords[_m_w + 3u]) * _metality_ColorModulator;",
                "        if (_m_fmt == 11u) {",
                "            vec3 _ln = _m_s8x3(_vboWords[_m_w + 4u]);",
                "            _m_nrm = (dot(_ln, _ln) > 1e-6) ? normalize(_ln) : vec3(0.0, 1.0, 0.0);",
                "        } else if (_m_fmt == 12u) {",
                "            _m_uv2 = _m_s16x2(_vboWords[_m_w + 4u]);",
                "        }",
                "    } else if (_m_fmt == 6u) {",
                "        _m_uv0 = _m_f2(_m_w + 3u);",
                "        _m_col = _metality_ColorModulator;",
                "        _m_midUv = vec4(_m_uv0, 0.0, 1.0);",
                "    } else if (_m_fmt == 7u) {",
                "        _m_uv0 = _m_f2(_m_w + 3u);",
                "        _m_col = _m_u8x4(_vboWords[_m_w + 5u]) * _metality_ColorModulator;",
                "        _m_midUv = vec4(_m_uv0, 0.0, 1.0);",
                "    }",
                "    _metality_Vertex = vec4(_m_pos, 1.0);",
                "    if (_m_fmt == 14u) {",
                "        _metality_Vertex = _metality_ModelViewMatrixInverse * (_metality_ProjectionMatrixInverse * vec4(_m_skyTriangle, 1.0, 1.0));",
                "        _m_col = vec4(_m_skyCol_aspect.xyz, 1.0);",
                "    }",
                "    _metality_Color = _m_col;",
                "    _metality_Normal = _m_nrm;",
                "    _metality_MultiTexCoord0 = vec4(_m_uv0, 0.0, 1.0);",
                "    _metality_MultiTexCoord1 = vec4(_m_uv2, 0.0, 1.0);",
                "    _metality_mc_midTexCoord = _m_midUv;",
                "    _metality_at_tangent = _m_tan;",
                "    vec3 _m_blockProbe = _m_quadCenterLocal + _m_camPos_ftc.xyz - _m_nrm * 0.05;",
                "    int _m_blkId = (_m_fmt == 1u || _m_fmt == 13u) ? _m_lookupBlockId(_m_blockProbe) : -1;",
                "    if (_metality_DrawMeta.x == 17 && _m_extraFloat0.y > 0.5) {",
                "        int _m_aquaticId = int(uint(_m_camInt.w) >> 16u);",
                // The biome tints water; glass and ice have no tint, only an even shade.
                "        bool _m_tinted = max(max(_m_col.r, _m_col.g), _m_col.b) - min(min(_m_col.r, _m_col.g), _m_col.b) > 0.01;",
                "        if (((_m_blkId <= 0 || _m_holdsWater) && _m_tinted) || _m_blkId == _m_aquaticId) {",
                "            _m_blkId = int(_m_extraFloat0.y + 0.5);",
                "        }",
                "    }",
                "    _metality_mc_Entity = vec4(float(_m_blkId), (_m_blkId > 0) ? 1.0 : 0.0, 0.0, 0.0);",
                "    vec3 _m_vWorld = _m_pos + _m_camPos_ftc.xyz;",
                "    _metality_at_midBlock = vec4(((floor(_m_blockProbe) + 0.5) - _m_vWorld) * 64.0, _m_emission);",
                "    vaPosition = _m_pos;",
                "    vaNormal = _m_nrm;",
                "    vaColor = _m_col;",
                "    vaUV0 = _m_uv0;",
                "    vaUV2 = ivec2(_m_uv2);"
        );
    }

    private static String injectIntoMainAndPost(
            String body,
            List<String> hoistedInits,
            List<String> prologueLines,
            String epilogueCode
    ) {
        Matcher m = VOID_MAIN_PATTERN.matcher(body);
        if (!m.find()) {
            return body;
        }
        int openBrace = m.end() - 1;
        StringBuilder inject = new StringBuilder();
        inject.append('\n');
        inject.append("    _m_uinit_0();\n");
        inject.append("    _metality_TexMats[0] = ").append(GLINT_DRAW).append(" ? mat4(1.0) : _metality_TextureMatrix0;\n");
        inject.append("    _metality_TexMats[1] = _metality_TextureMatrix1;\n");
        for (String p : prologueLines) {
            inject.append(p).append('\n');
        }
        for (String h : hoistedInits) {
            inject.append(h).append('\n');
        }
        String withPrologue = body.substring(0, openBrace + 1) + inject + body.substring(openBrace + 1);
        if (epilogueCode.isEmpty()) {
            return withPrologue;
        }
        // Find matching closing brace of main()
        int depth = 0;
        int startBrace = openBrace;
        int closeBrace = -1;
        for (int i = startBrace; i < withPrologue.length(); ++i) {
            char c = withPrologue.charAt(i);
            if (c == '{') ++depth;
            else if (c == '}') {
                --depth;
                if (depth == 0) {
                    closeBrace = i;
                    break;
                }
            }
        }
        if (closeBrace < 0) {
            return withPrologue;
        }
        String inner = withPrologue.substring(startBrace + 1, closeBrace);
        // Also inject before early `return;` statements inside main() if needed!
        String trimmedEpi = epilogueCode.trim();
        inner = inner.replaceAll("\\breturn\\s*;", "{ " + Matcher.quoteReplacement(trimmedEpi) + " return; }");
        return withPrologue.substring(0, startBrace + 1)
                + inner
                + epilogueCode
                + withPrologue.substring(closeBrace);
    }

    private record ParsedDeclarator(String name, String arraySuffix, String initializer) {}

    private static List<String> splitCommaDeclarators(String s) {
        List<String> parts = new ArrayList<>();
        int paren = 0;
        int bracket = 0;
        int start = 0;
        for (int i = 0; i < s.length(); ++i) {
            char c = s.charAt(i);
            if (c == '(') ++paren;
            else if (c == ')' && paren > 0) --paren;
            else if (c == '[') ++bracket;
            else if (c == ']' && bracket > 0) --bracket;
            else if (c == ',' && paren == 0 && bracket == 0) {
                parts.add(s.substring(start, i).trim());
                start = i + 1;
            }
        }
        if (start < s.length()) {
            parts.add(s.substring(start).trim());
        }
        return parts;
    }

    private static ParsedDeclarator parseSingleDeclarator(String part) {
        String s = part.trim();
        String init = null;
        int eq = -1;
        int paren = 0;
        int bracket = 0;
        for (int i = 0; i < s.length(); ++i) {
            char c = s.charAt(i);
            if (c == '(') ++paren;
            else if (c == ')' && paren > 0) --paren;
            else if (c == '[') ++bracket;
            else if (c == ']' && bracket > 0) --bracket;
            else if (c == '=' && paren == 0 && bracket == 0) {
                eq = i;
                break;
            }
        }
        if (eq > 0) {
            init = s.substring(eq + 1).trim();
            s = s.substring(0, eq).trim();
        }
        int br = s.indexOf('[');
        String arr = "";
        if (br > 0) {
            arr = s.substring(br).trim();
            s = s.substring(0, br).trim();
        }
        return new ParsedDeclarator(s, arr, init);
    }

    private static boolean referencesNonConst(String expr, Set<String> knownConsts) {
        // Any identifier not in knownConsts/SAFE_CONST_TOKENS means it touches uniforms/varyings/globals/functions
        int n = expr.length();
        for (int i = 0; i < n; ) {
            char c = expr.charAt(i);
            if (Character.isLetter(c) || c == '_') {
                int j = i + 1;
                while (j < n && (Character.isLetterOrDigit(expr.charAt(j)) || expr.charAt(j) == '_')) ++j;
                String id = expr.substring(i, j);
                if (!knownConsts.contains(id) && !SAFE_CONST_TOKENS.contains(id)) {
                    return true;
                }
                i = j;
            } else if (c == '.') {
                // skip member/swizzle name after '.'
                ++i;
                while (i < n && (Character.isLetterOrDigit(expr.charAt(i)) || expr.charAt(i) == '_')) ++i;
            } else {
                ++i;
            }
        }
        return false;
    }

    private static int samplerPriorityTier(String canon) {
        return switch (canon) {
            case "gtexture", "lightmap", "shadowtex0", "shadowtex1" -> 0;
            case "noisetex", "depthtex0", "depthtex1", "depthtex2",
                    "shadowcolor0", "shadowcolor1", "normals", "specular", "glintTexture", "dhBlockAtlas" -> 1;
            default -> 2;
        };
    }

    static String canonicalSamplerName(String rawName) {
        return switch (rawName) {
            case "tex", "texture", "gtexture" -> "gtexture";
            case "dhDepthTex" -> "dhDepthTex0";
            case "gcolor" -> "colortex0";
            case "gdepth" -> "colortex1";
            case "gnormal" -> "colortex2";
            case "composite" -> "colortex3";
            case "gaux1" -> "colortex4";
            case "gaux2" -> "colortex5";
            case "gaux3" -> "colortex6";
            case "gaux4" -> "colortex7";
            case "depthtex" -> "depthtex0";
            case "shadow" -> "shadowtex0";
            case "watershadow" -> "shadowtex1";
            case "shadowcolor" -> "shadowcolor0";
            default -> rawName;
        };
    }

    private static String coerceUniformExpr(String uType, String uName, String expr) {
        if ("vec4".equals(uType) && ("fogColor".equals(uName) || "skyColor".equals(uName)
                || "cameraPosition".equals(uName) || "previousCameraPosition".equals(uName)
                || "sunPosition".equals(uName) || "moonPosition".equals(uName)
                || "shadowLightPosition".equals(uName) || "upPosition".equals(uName)
                || "playerLookVector".equals(uName) || "eyePosition".equals(uName))) {
            return "vec4((" + expr + "), 1.0)";
        }
        if ("vec3".equals(uType) && "lightningBoltPosition".equals(uName)) {
            return "((" + expr + ").xyz)";
        }
        if ("float".equals(uType)) {
            return "float(" + expr + ")";
        }
        if ("int".equals(uType)) {
            return "int(" + expr + ")";
        }
        if ("bool".equals(uType)) {
            if ("(false)".equals(expr) || "(true)".equals(expr) || "false".equals(expr) || "true".equals(expr)) {
                return expr;
            }
            return "bool(" + expr + ")";
        }
        if ("vec2".equals(uType) && ("eyeBrightness".equals(uName) || "eyeBrightnessSmooth".equals(uName) || "atlasSize".equals(uName))) {
            return "vec2(" + expr + ")";
        }
        if ("ivec2".equals(uType) && "texelSize".equals(uName)) {
            return "ivec2(" + expr + ")";
        }
        return expr;
    }

    private static boolean isKnownCustomAttr(String name) {
        return "mc_Entity".equals(name)
                || "mc_midTexCoord".equals(name)
                || "at_tangent".equals(name)
                || "at_midBlock".equals(name)
                || "vaPosition".equals(name)
                || "vaNormal".equals(name)
                || "vaColor".equals(name)
                || "vaUV0".equals(name)
                || "vaUV2".equals(name);
    }

    private static boolean isIntType(String t) {
        return "int".equals(t) || "uint".equals(t)
                || t.startsWith("ivec") || t.startsWith("uvec") || "bool".equals(t);
    }

    private static String zeroInitForType(String t) {
        return switch (t) {
            case "bool" -> "false";
            case "int" -> "0";
            case "uint" -> "0u";
            case "vec2" -> "vec2(0.0)";
            case "vec3" -> "vec3(0.0)";
            case "vec4" -> "vec4(0.0)";
            case "ivec2" -> "ivec2(0)";
            case "ivec3" -> "ivec3(0)";
            case "ivec4" -> "ivec4(0)";
            case "mat3" -> "mat3(1.0)";
            case "mat4" -> "mat4(1.0)";
            default -> "0.0";
        };
    }

    private static int[] extractColortexReads(String source) {
        Set<Integer> ids = new LinkedHashSet<>();
        Matcher m = COLORTEX_REF_PATTERN.matcher(source);
        while (m.find()) {
            String full = m.group(0);
            try {
                if (m.group(2) != null) {
                    ids.add(Integer.parseInt(m.group(2)));
                } else if (m.group(1) != null) {
                    ids.add(3 + Integer.parseInt(m.group(1)));
                } else if (full.endsWith("gcolor")) {
                    ids.add(0);
                } else if (full.endsWith("gdepth")) {
                    ids.add(1);
                } else if (full.endsWith("gnormal")) {
                    ids.add(2);
                } else if (full.endsWith("composite")) {
                    ids.add(3);
                }
            } catch (NumberFormatException ignored) {}
        }
        return ids.stream().mapToInt(Integer::intValue).toArray();
    }

    private static boolean containsDiscard(String source) {
        return Pattern.compile("\\bdiscard\\s*;").matcher(source).find();
    }

    private static String renameShadowedGlsl450Builtins(String source) {
        String out = source;
        for (int i = 0; i < SHADOWABLE_GLSL450_BUILTINS.length; ++i) {
            // The plain search is far cheaper than the pattern, and most shaders define none of these.
            if (out.contains(SHADOWABLE_GLSL450_BUILTINS[i]) && SHADOWABLE_BUILTIN_DEF_PATTERNS[i].matcher(out).find()) {
                out = SHADOWABLE_BUILTIN_CALL_PATTERNS[i].matcher(out)
                        .replaceAll("_metality_user_" + SHADOWABLE_GLSL450_BUILTINS[i]);
            }
        }
        return out;
    }

    private static boolean detectNeighborSampling(String source) {
        if (source.contains("textureOffset")) {
            return true;
        }
        boolean samplesScreenBuffer = source.contains("colortex") || source.contains("depthtex");
        if (!samplesScreenBuffer) {
            return false;
        }
        return source.contains("* texel") || source.contains("texelSize *")
                || source.contains("+ off") || source.contains("offsets[")
                || source.contains("GaussianBlur")
                || source.contains("BloomTile") || source.contains("DoBloom");
    }
}
