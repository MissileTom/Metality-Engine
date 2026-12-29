package dev.metality.mc263.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.metality.mc263.shader.IrisEntityIds;
import net.minecraft.client.model.Model;
import net.minecraft.client.renderer.SubmitNodeCollection;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.texture.UvMapping;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(SubmitNodeCollection.class)
public abstract class SubmitNodeCollectionMixin {
    @Inject(method = "submitModel(Lnet/minecraft/client/model/Model;Ljava/lang/Object;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/rendertype/RenderType;IIILnet/minecraft/client/renderer/texture/UvMapping;I)V", at = @At("HEAD"))
    private <S> void metality$model(Model<? super S> model, S state, PoseStack pose, RenderType type, int light,
            int overlay, int colour, UvMapping uv, int outline, CallbackInfo ci) {
        metality$note(type);
    }

    @Inject(method = "submitCustomGeometry", at = @At("HEAD"))
    private void metality$geometry(PoseStack pose, RenderType type,
            SubmitNodeCollector.CustomGeometryRenderer renderer, CallbackInfo ci) {
        metality$note(type);
    }

    @Unique
    private static void metality$note(RenderType type) {
        if (!IrisEntityIds.insideEntity()) return;
        Object binding = ((RenderSetupAccessor) (Object) ((RenderTypeAccessor) type).metality$setup())
                .metality$textures().get("Sampler0");
        if (binding != null) IrisEntityIds.drawnWith(((TextureBindingAccessor) binding).metality$location());
    }
}
