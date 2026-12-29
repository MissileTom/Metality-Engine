package dev.metality.mc263.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.metality.mc263.shader.IrisWaterShade;
import dev.metality.mc263.shader.LavaExposure;
import dev.metality.mc263.shader.Mc263IrisBridge;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.block.FluidRenderer;
import net.minecraft.client.renderer.chunk.RenderSectionRegion;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.Slice;

@Mixin(FluidRenderer.class)
abstract class FluidRendererMixin {
    // Vanilla tests the top directly and uses shouldRenderFace for the other five faces.
    @ModifyExpressionValue(method = "tesselate", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/block/FluidRenderer;isNeighborSameFluid(Lnet/minecraft/world/level/material/FluidState;Lnet/minecraft/world/level/material/FluidState;)Z"),
            require = 1, allow = 1)
    private boolean metality$coveredLavaTop(boolean covered, BlockAndTintGetter level, BlockPos pos,
            FluidRenderer.Output output, BlockState state, FluidState fluid) {
        return covered || (Mc263IrisBridge.isLegacyIrisActive()
                && fluid.isSourceOfType(Fluids.LAVA) && LavaExposure.hidden(level, pos));
    }

    // The two U samples after the overlay check belong to vertical faces only.
    // Top and bottom UVs, including the flow-angle rotation, must stay untouched.
    @WrapOperation(method = "tesselate", slice = @Slice(from = @At(ordinal = 0, value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/block/FluidModel;overlayMaterial()Lnet/minecraft/client/resources/model/sprite/Material$Baked;")),
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/texture/TextureAtlasSprite;getU(F)F"),
            require = 2, allow = 2)
    private float metality$lavaSideU(TextureAtlasSprite sprite, float u, Operation<Float> original,
            @Local(argsOnly = true) FluidState fluid) {
        if (fluid.getType() == Fluids.LAVA && Mc263IrisBridge.isLegacyIrisActive()) {
            u = LavaExposure.sideU(u);
        }
        return original.call(sprite, u);
    }

    /** Only chunk sections write one brightness byte per corner; see SectionBufferBuilderMixin. */
    @ModifyVariable(method = "tesselate", at = @At("HEAD"), argsOnly = true)
    private FluidRenderer.Output metality$shadeWaterSurface(FluidRenderer.Output output, BlockAndTintGetter level,
            BlockPos pos, FluidRenderer.Output same, BlockState state, FluidState fluid) {
        if (!(level instanceof RenderSectionRegion) || !fluid.is(FluidTags.WATER)
                || !Mc263IrisBridge.isLegacyIrisActive()
                || !Minecraft.getInstance().options.ambientOcclusion().get()) return output;
        return (layer, x, y, z, quad, colour, brightness, light) -> output.put(layer, x, y, z, quad, colour,
                IrisWaterShade.surface(level, pos, quad, brightness), light);
    }
}
