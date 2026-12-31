package dev.metality.mc263.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.metality.mc263.shader.Mc263EntityShadowRecorder;
import dev.metality.mc263.shader.Mc263IrisBridge;
import dev.metality.mc263.shader.Mc263ShaderRuntime;
import dev.metality.mc263.shader.ShadowSectionSource;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.extract.LevelExtractor;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 第一人稱時原版 {@link LevelExtractor#extractVisibleEntities} 會略過本地玩家模型，
 * 導致第一人稱低頭看不到自己的真實 3D Skin 陰影；此 Mixin 額外擷取第一人稱相機實體狀態供陰影圖錄製。
 */
@Mixin(LevelExtractor.class)
public abstract class LevelExtractorMixin {

    @Shadow
    @Final
    private Minecraft minecraft;

    @Shadow
    protected abstract EntityRenderState extractEntity(Entity entity, float partialTick);

    /** The game builds only what the camera sees. A shadow needs its caster built too. */
    @ModifyExpressionValue(method = "extract", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/LevelRenderer;visibleSections()Lit/unimi/dsi/fastutil/objects/ObjectArrayList;"))
    private ObjectArrayList<SectionRenderDispatcher.RenderSection> metality$buildShadowSections(
            ObjectArrayList<SectionRenderDispatcher.RenderSection> visible) {
        var casters = ((ShadowSectionSource) this.minecraft.levelRenderer).metality$casterSections();
        if (casters.isEmpty()) return visible;
        var all = new ObjectArrayList<SectionRenderDispatcher.RenderSection>(visible.size() + casters.size());
        all.addAll(visible);
        all.addAll(casters);
        return all;
    }

    @Inject(method = "extractVisibleEntities", at = @At("RETURN"))
    private void metality$captureFirstPersonEntityState(
            Camera camera,
            Frustum frustum,
            DeltaTracker deltaTracker,
            LevelRenderState levelRenderState,
            CallbackInfo ci
    ) {
        Mc263EntityShadowRecorder.shadowCasters().clear();
        if (Mc263IrisBridge.isLegacyIrisActive()) {
            Mc263EntityShadowRecorder.setFirstPersonPlayerState(null);
            metality$extractShadowCasters(camera, deltaTracker, levelRenderState);
            return;
        }
        if (!Mc263ShaderRuntime.isApertureWorldShaderActive() || camera == null || camera.isDetached()) {
            Mc263EntityShadowRecorder.setFirstPersonPlayerState(null);
            return;
        }
        Entity camEntity = camera.entity();
        if (camEntity == null
                || !camEntity.isAlive()
                || camEntity.isSpectator()
                || camEntity.isInvisible()
                || (camEntity instanceof LivingEntity living && living.isSleeping())
                || this.minecraft == null
                || this.minecraft.level == null) {
            Mc263EntityShadowRecorder.setFirstPersonPlayerState(null);
            return;
        }
        boolean run = !this.minecraft.level.tickRateManager().isEntityFrozen(camEntity);
        float partialTick = deltaTracker.getGameTimeDeltaPartialTick(run);
        if (camEntity.tickCount == 0) {
            camEntity.xOld = camEntity.getX();
            camEntity.yOld = camEntity.getY();
            camEntity.zOld = camEntity.getZ();
        }
        EntityRenderState fpState = this.extractEntity(camEntity, partialTick);
        Mc263EntityShadowRecorder.setFirstPersonPlayerState(fpState);
    }

    @Unique
    private void metality$extractShadowCasters(Camera camera, DeltaTracker deltaTracker, LevelRenderState state) {
        ClientLevel level = this.minecraft.level;
        if (camera == null || level == null || !Mc263IrisBridge.hasShadowMap(level)) return;
        // Iris drops the vanilla round shadows whenever the pack draws a shadow map.
        for (EntityRenderState visible : state.entityRenderStates) visible.shadowPieces.clear();
        Vec3 eye = camera.position();
        for (Entity entity : level.entitiesForRendering()) {
            boolean spectator = entity instanceof Player player && player.isSpectator();
            if (!Mc263IrisBridge.castsShadow(entity == this.minecraft.player, spectator, entity.getX() - eye.x,
                    entity.getY() - eye.y, entity.getZ() - eye.z,
                    Math.max(entity.getBbWidth(), entity.getBbHeight()))) continue;
            if (entity.tickCount == 0) {
                entity.xOld = entity.getX();
                entity.yOld = entity.getY();
                entity.zOld = entity.getZ();
            }
            float partial = deltaTracker.getGameTimeDeltaPartialTick(!level.tickRateManager().isEntityFrozen(entity));
            EntityRenderState caster = this.extractEntity(entity, partial);
            caster.shadowPieces.clear();
            caster.nameTag = null;
            caster.scoreText = null;
            Mc263EntityShadowRecorder.shadowCasters().add(caster);
        }
    }
}
