package dev.metality.mc263.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.vertex.VertexSorting;
import dev.metality.mc263.shader.Mc263IrisBridge;
import dev.metality.mc263.shader.SectionEmission;
import net.minecraft.world.level.block.state.BlockState;
import dev.metality.backend.MetalGpuDevice;
import dev.metality.mc263.shader.Mc263ShaderRuntime;
import dev.metality.mc263.world.Mc263ChunkAdapter;
import net.minecraft.client.renderer.SectionBufferBuilderPack;
import net.minecraft.client.renderer.chunk.RenderSectionRegion;
import net.minecraft.client.renderer.chunk.SectionCompiler;
import net.minecraft.core.SectionPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 攔截 Minecraft 26.3 SectionCompiler.compile()：將更新後之 16x16x16 區塊同步送入 Metality NEON 網格管線與 GPU ICB 資源池。
 */
@Mixin(SectionCompiler.class)
public abstract class SectionCompilerMixin {
    @WrapMethod(method = "compile")
    private SectionCompiler.Results metality$scopeEmission(SectionPos pos, RenderSectionRegion region,
            VertexSorting sorting, SectionBufferBuilderPack buffers, Operation<SectionCompiler.Results> original) {
        if (!Mc263IrisBridge.isLegacyIrisActive()) {
            return original.call(pos, region, sorting, buffers);
        }
        return SectionEmission.compile(() -> original.call(pos, region, sorting, buffers));
    }

    @ModifyExpressionValue(method = "compile", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/chunk/RenderSectionRegion;getBlockState(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;"),
            require = 1)
    private BlockState metality$captureEmission(BlockState state) {
        SectionEmission.set(state.getLightEmission());
        return state;
    }



    @Inject(method = "compile", at = @At("HEAD"))
    private void metality$feedNativeTerrainPipeline(
            SectionPos sectionPos,
            RenderSectionRegion region,
            VertexSorting vertexSorting,
            SectionBufferBuilderPack buffers,
            CallbackInfoReturnable<SectionCompiler.Results> cir
    ) {
        if (!Mc263ShaderRuntime.isNativeWorldSceneNeeded()) {
            return;
        }
        MetalGpuDevice device = MetalGpuDevice.getInstance();
        if (device != null) {
            Mc263ChunkAdapter.onCompileSection(device, sectionPos, region);
        }
    }
}
