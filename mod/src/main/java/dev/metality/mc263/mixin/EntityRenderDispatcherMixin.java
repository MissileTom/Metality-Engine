package dev.metality.mc263.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.metality.mc263.shader.IrisEntityIds;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Tells {@link IrisEntityIds} which entity the following models belong to. */
@Mixin(EntityRenderDispatcher.class)
public abstract class EntityRenderDispatcherMixin {
    @Inject(method = "submit", at = @At("HEAD"))
    private <S extends EntityRenderState> void metality$beginEntity(S state, CameraRenderState camera,
            double x, double y, double z, PoseStack pose, SubmitNodeCollector collector, CallbackInfo ci) {
        IrisEntityIds.beginEntity(state);
    }

    @Inject(method = "submit", at = @At("RETURN"))
    private <S extends EntityRenderState> void metality$endEntity(S state, CameraRenderState camera,
            double x, double y, double z, PoseStack pose, SubmitNodeCollector collector, CallbackInfo ci) {
        IrisEntityIds.endEntity();
    }
}
