package dev.metality.mc263.mixin;

import dev.metality.mc263.shader.IrisInsetFace;
import dev.metality.mc263.shader.Mc263IrisBridge;
import net.fabricmc.fabric.impl.client.indigo.renderer.mesh.QuadViewImpl;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Indigo's default mode skips its own inset blend for vanilla models. Sodium always blends. */
@Pseudo
@Mixin(targets = "net.fabricmc.fabric.impl.client.indigo.renderer.aocalc.AoCalculator", remap = false)
abstract class IndigoInsetFaceMixin {
    @Shadow private BlockAndTintGetter level;
    @Shadow private BlockState state;
    @Shadow private BlockPos pos;

    @Shadow private void blendedPartialFace(QuadViewImpl quad, Direction lightFace, Direction shadeFace) {
        throw new AssertionError();
    }

    @Inject(method = "calcFastVanilla", at = @At("HEAD"), cancellable = true)
    private void metality$blendInsetFace(QuadViewImpl quad, CallbackInfo ci) {
        if (Mc263IrisBridge.isLegacyIrisActive()
                && IrisInsetFace.blends(quad.geometryFlags(), state.isCollisionShapeFullBlock(level, pos))) {
            blendedPartialFace(quad, quad.lightFace(), quad.shadeDirectionOverride());
            ci.cancel();
        }
    }
}
