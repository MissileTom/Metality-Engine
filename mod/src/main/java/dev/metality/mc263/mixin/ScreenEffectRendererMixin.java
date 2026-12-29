package dev.metality.mc263.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.metality.mc263.shader.Mc263IrisBridge;
import net.minecraft.client.renderer.ScreenEffectRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.state.level.PlayerRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Leaves out Minecraft's blue water texture under water when the shader pack draws its own. */
@Mixin(ScreenEffectRenderer.class)
public abstract class ScreenEffectRendererMixin {
    @Inject(method = "submitWater", at = @At("HEAD"), cancellable = true)
    private static void metality$skipUnderwaterOverlay(PlayerRenderState.WaterOverlay overlay, PoseStack poseStack,
            SubmitNodeCollector collector, CallbackInfo ci) {
        if (Mc263IrisBridge.shouldDisableUnderwaterOverlay()) {
            ci.cancel();
        }
    }
}
