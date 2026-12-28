package dev.metality.mc263.mixin;

import dev.metality.mc263.shader.IrisCornerLight;
import dev.metality.mc263.shader.Mc263IrisBridge;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Indigo builds its own AO corners without going through BlockModelLighter. */
@Pseudo
@Mixin(targets = "net.fabricmc.fabric.impl.client.indigo.renderer.aocalc.AoCalculator", remap = false)
abstract class IndigoCornerLightMixin {
    @Inject(method = "meanLight(IIIIZZZZ)I", at = @At("HEAD"), cancellable = true)
    private static void metality$legacyCornerLight(int a, int b, int c, int d,
            boolean validA, boolean validB, boolean validC, boolean validD,
            CallbackInfoReturnable<Integer> result) {
        if (Mc263IrisBridge.isLegacyIrisActive()) {
            result.setReturnValue(IrisCornerLight.blend(a, b, c, d));
        }
    }
}
