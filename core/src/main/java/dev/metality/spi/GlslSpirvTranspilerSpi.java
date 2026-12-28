package dev.metality.spi;

/**
 * 版本無關之 GLSL -> SPIR-V -> MSL 轉譯服務供應介面（由 :mod 透過 LWJGL Shaderc / Spvc 註冊實作）。
 * 使 :core 保持零 Minecraft / LWJGL / Vulkan 位元組碼相依。
 */
@FunctionalInterface
public interface GlslSpirvTranspilerSpi {

    /** True only if independent calls are safe away from the render thread. */
    default boolean supportsConcurrentTranslation() { return false; }

    enum ShaderStage {
        VERTEX,
        FRAGMENT,
        COMPUTE
    }

    record TranspiledMsl(
            String mslSource,
            String entryPointName,
            int discardOpCount,
            int relaxedFp16Decorations,
            int inlinedSamplers
    ) {}

    TranspiledMsl transpileLegacyGlslToMsl(
            String shaderLabel,
            ShaderStage stage,
            String preprocessedGlsl,
            boolean stripDiscardForSolidHsr
    );

    default TranspiledMsl transpileLegacyGlslToMsl(
            String shaderLabel,
            ShaderStage stage,
            String preprocessedGlsl,
            boolean stripDiscardForSolidHsr,
            boolean enableRelaxedFp16
    ) {
        return transpileLegacyGlslToMsl(shaderLabel, stage, preprocessedGlsl, stripDiscardForSolidHsr);
    }
}
