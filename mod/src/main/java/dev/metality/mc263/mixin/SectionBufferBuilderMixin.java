package dev.metality.mc263.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.mojang.blaze3d.vertex.SectionBufferBuilder;
import dev.metality.mc263.shader.SectionEmission;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(SectionBufferBuilder.class)
abstract class SectionBufferBuilderMixin {
    // Vanilla and Indigo have separate face writers. Both compose the first word as
    // (Z << 16) | (Y << 8) | X. The high byte drops out of both shifted channels.
    @ModifyReturnValue(method = "packPositionChannel(F)I", at = @At("RETURN"), require = 1)
    private static int metality$packEmission(int channel) {
        return SectionEmission.pack(channel);
    }
}
