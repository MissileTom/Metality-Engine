package dev.metality.mc263.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.SectionBufferBuilder;
import dev.metality.mc263.shader.IrisWaterShade;
import dev.metality.mc263.shader.SectionEmission;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin(SectionBufferBuilder.class)
abstract class SectionBufferBuilderMixin {
    // Vanilla and Indigo have separate face writers. Both compose the first word as
    // (Z << 16) | (Y << 8) | X. The high byte drops out of both shifted channels.
    @ModifyReturnValue(method = "packPositionChannel(F)I", at = @At("RETURN"), require = 1)
    private static int metality$packEmission(int channel) {
        return SectionEmission.pack(channel);
    }

    // Water may bring its own brightness for each corner (IrisWaterShade). Vanilla only repeats one byte.
    @ModifyArg(method = "addFluidQuad", at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/vertex/SectionBufferBuilder;addQuad(Lnet/minecraft/client/resources/model/geometry/BakedQuad;FFFIIJ)V"),
            index = 5, require = 1)
    private int metality$cornerBrightness(int repeated, @Local(argsOnly = true, ordinal = 1) int brightness) {
        return IrisWaterShade.corners(brightness);
    }
}
