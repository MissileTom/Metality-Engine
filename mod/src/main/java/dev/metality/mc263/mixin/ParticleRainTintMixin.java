package dev.metality.mc263.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.metality.mc263.shader.Mc263IrisBridge;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

/** Honour Particle Rain 4.0.5's dontTintWithShaders option for the water-colour tint.
 * Leave its pipeline registration and all Iris API lookups untouched.
 */
@Pseudo
@Mixin(targets = "pigcart.particlerain.config.ParticleData$TintType$1", remap = false)
abstract class ParticleRainTintMixin {
    @ModifyExpressionValue(method = "applyTint", at = @At(value = "INVOKE",
            target = "Lpigcart/particlerain/compat/IrisCompat;shadersEnabled()Z"), require = 0)
    private boolean metality$usingShaderPack(boolean irisActive) {
        return irisActive || Mc263IrisBridge.isLegacyIrisActive();
    }
}
