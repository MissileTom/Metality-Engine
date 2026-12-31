package dev.metality.mc263.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.resource.GraphicsResourceAllocator;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import dev.metality.mc263.bench.MetalityFrameProfiler;
import dev.metality.mc263.dh.FarTerrainOrder;
import dev.metality.mc263.shader.IrisShadowSections;
import dev.metality.mc263.shader.Mc263EntityShadowRecorder;
import dev.metality.mc263.shader.Mc263IrisBridge;
import dev.metality.mc263.shader.Mc263ShaderRuntime;
import dev.metality.mc263.shader.ShadowSectionSource;
import dev.metality.mc263.world.Mc263ChunkAdapter;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderBuffers;
import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.client.renderer.ViewArea;
import net.minecraft.client.renderer.WeatherEffectRenderer;
import net.minecraft.client.renderer.WorldBorderRenderer;
import net.minecraft.client.renderer.chunk.ChunkSectionLayerGroup;
import net.minecraft.client.renderer.chunk.ChunkSectionsToRender;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import net.minecraft.client.renderer.state.OptionsRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.chunk.DataLayer;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4fStack;
import org.joml.Matrix4fc;
import org.joml.Vector4f;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.function.LongPredicate;

/**
 * 攔截 Minecraft 26.3 {@link LevelRenderer#render} 返回點，在繪製 HUD 與 Benchmark Readback 前
 * 執行 Metality Apple Silicon 即時多通道 HDR 世界光影合成。
 */
@Mixin(LevelRenderer.class)
public abstract class LevelRendererMixin implements ShadowSectionSource {

    @Shadow
    @Final
    private GameRenderer gameRenderer;

    @Shadow
    @Final
    private LevelRenderState levelRenderState;

    @Shadow
    @Final
    private OptionsRenderState optionsRenderState;

    @Shadow
    @Final
    private WeatherEffectRenderer weatherEffectRenderer;

    @Shadow
    @Final
    private WorldBorderRenderer worldBorderRenderer;

    @Shadow
    @Final
    private TextureManager textureManager;

    @Shadow
    @Final
    private EntityRenderDispatcher entityRenderDispatcher;

    @Shadow
    @Final
    private FeatureRenderDispatcher featureRenderDispatcher;

    @Unique
    private final SubmitNodeStorage metality$fpShadowStorage = new SubmitNodeStorage();

    @Shadow
    private GpuSampler chunkLayerSampler;

    @Shadow
    private ViewArea viewArea;

    @Unique
    private final FarTerrainOrder metality$farTerrainOrder = new FarTerrainOrder();

    @Shadow
    private boolean shouldRenderSky() {
        throw new AssertionError();
    }

    @Shadow
    private void blitSky(RenderPass renderPass, GpuSampler sampler) {
        throw new AssertionError();
    }

    @Inject(method = "resetLevelRenderData", at = @At("HEAD"))
    private void metality$onResetLevelRenderData(CallbackInfo ci) {
        Mc263ChunkAdapter.invalidateAllSections();
        Mc263ShaderRuntime.resetTemporalHistory();
        metality$casterSections.clear();
        metality$casterChunks = null;
    }

    @Inject(method = "render", at = @At("HEAD"))
    private void metality$beginWorldShaders(
            GraphicsResourceAllocator allocator,
            boolean renderBlockOutline,
            CameraRenderState cameraRenderState,
            GpuBufferSlice fogBuffer,
            boolean shouldRenderHudEffects,
            CallbackInfo ci
    ) {
        if (MetalityFrameProfiler.ENABLED) {
            MetalityFrameProfiler.onLevelRenderBegin();
        }
        Mc263ShaderRuntime.onLevelRenderBegin(
                this.gameRenderer,
                this.levelRenderState,
                cameraRenderState,
                cameraRenderState.fogData.color
        );
        if (Mc263IrisBridge.isMainPassInterceptActive()) {
            metality$prepareShadowCasters(cameraRenderState);
        }
    }

    @Unique
    private final IrisShadowSections metality$shadowSections = new IrisShadowSections();

    /** The sections drawn into the shadow map, which the game must also keep built. */
    @Unique
    private final ObjectArrayList<SectionRenderDispatcher.RenderSection> metality$casterSections = new ObjectArrayList<>();

    @Unique
    private ChunkSectionsToRender metality$casterChunks;

    @Unique
    private boolean metality$groupingCasters;

    @Override
    public List<SectionRenderDispatcher.RenderSection> metality$casterSections() {
        return metality$casterSections;
    }

    @WrapOperation(method = "render", at = {
            @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/LevelRenderer;prepareChunkRenders(Lorg/joml/Matrix4fc;Z)Lnet/minecraft/client/renderer/chunk/ChunkSectionsToRender;"),
            @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/LevelRenderer;prepareChunkRendersIndirect(Lorg/joml/Matrix4fc;Z)Lnet/minecraft/client/renderer/chunk/ChunkSectionsToRender;")
    })
    private ChunkSectionsToRender metality$prepareShadowSections(
            LevelRenderer self, Matrix4fc modelView, boolean flag, Operation<ChunkSectionsToRender> original) {
        ChunkSectionsToRender visible = original.call(self, modelView, flag);
        CameraRenderState camera = levelRenderState.cameraRenderState;
        metality$casterChunks = null;
        metality$casterSections.clear();
        if (viewArea == null || !Mc263IrisBridge.aimShadowSections(metality$shadowSections, camera)) return visible;
        var daylight = Minecraft.getInstance().level.getLightEngine().getLayerListener(LightLayer.SKY);
        LongPredicate dark = node -> {
            DataLayer light = daylight.getDataLayerData(SectionPos.of(node));
            return light != null && light.isEmpty();
        };
        for (var section : viewArea.getSections()) {
            BlockPos corner = section.getRenderOrigin();
            if (metality$shadowSections.casts((float) (corner.getX() + 8 - camera.pos.x),
                    (float) (corner.getY() + 8 - camera.pos.y), (float) (corner.getZ() + 8 - camera.pos.z))
                    && !IrisShadowSections.buried(section.getSectionNode(), dark)) {
                metality$casterSections.add(section);
            }
        }
        metality$groupingCasters = true;
        try {
            metality$casterChunks = original.call(self, modelView, flag);
        } finally {
            metality$groupingCasters = false;
        }
        return visible;
    }

    @ModifyExpressionValue(method = "extractSectionDrawGroups", at = @At(value = "FIELD", opcode = Opcodes.GETFIELD,
            target = "Lnet/minecraft/client/renderer/LevelRenderer;visibleSections:Lit/unimi/dsi/fastutil/objects/ObjectArrayList;"))
    private ObjectArrayList<SectionRenderDispatcher.RenderSection> metality$groupShadowSections(
            ObjectArrayList<SectionRenderDispatcher.RenderSection> visible) {
        return metality$groupingCasters ? metality$casterSections : visible;
    }

    @Unique
    private FeatureRenderDispatcher.PreparedFrame metality$casterFrame;

    @Unique
    private FeatureRenderDispatcher metality$shadowFeatures;

    @Unique
    private RenderBuffers metality$shadowBuffers;

    @Unique
    private FeatureRenderDispatcher metality$shadowDispatcher() {
        if (metality$shadowFeatures == null) {
            var mc = net.minecraft.client.Minecraft.getInstance();
            metality$shadowBuffers = new RenderBuffers(1);
            metality$shadowFeatures = new FeatureRenderDispatcher(metality$shadowBuffers,
                    mc.getModelManager(), mc.getAtlasManager(), mc.font, gameRenderer.gameRenderState());
        }
        return metality$shadowFeatures;
    }

    @Inject(method = "close", at = @At("HEAD"))
    private void metality$closeShadowDispatcher(CallbackInfo ci) {
        if (metality$shadowFeatures != null) {
            metality$shadowFeatures.close();
            metality$shadowFeatures = null;
            metality$shadowBuffers.close();
            metality$shadowBuffers = null;
        }
    }

    @Inject(method = "executeSolid", at = @At("HEAD"))
    private void metality$beforeSolidWorldPass(
            ChunkSectionsToRender chunkSections,
            ChunkSectionsToRender.ImprovedFogTextures fogTextures,
            FeatureRenderDispatcher.PreparedFrame preparedFrame,
            RenderPass renderPass,
            boolean improvedFog,
            CallbackInfo ci
    ) {
        ChunkSectionsToRender casters = metality$casterChunks;
        if (casters != null && renderPass != null && Mc263IrisBridge.beginRealShadowPass()) {
            try {
                GpuTextureView blockAtlas = this.textureManager.getTexture(TextureAtlas.LOCATION_BLOCKS).textureView();
                casters.renderGroup(ChunkSectionLayerGroup.OPAQUE, renderPass, this.chunkLayerSampler, blockAtlas, fogTextures, false, improvedFog);
                if (metality$casterFrame != null) {
                    FeatureRenderDispatcher.renderAllFeatures(renderPass, metality$casterFrame);
                }
                Mc263IrisBridge.snapshotOpaqueShadowDepth();
                casters.renderGroup(ChunkSectionLayerGroup.TRANSLUCENT, renderPass, this.chunkLayerSampler, blockAtlas, fogTextures, false, improvedFog);
            } finally {
                Mc263IrisBridge.endRealShadowPass();
            }
        }
        boolean skyComesLate = renderPass != null && Mc263IrisBridge.drawsDistantHorizons()
                && this.optionsRenderState.improvedFog && shouldRenderSky();
        metality$farTerrainOrder.draw(skyComesLate,
                () -> blitSky(renderPass, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST)),
                Mc263IrisBridge::renderDistantHorizonsOpaque);
        if (Mc263ShaderRuntime.isApertureWorldShaderActive() && !Mc263IrisBridge.isMainPassInterceptActive()) {
            Mc263EntityShadowRecorder.setRecording(true);
        }
    }

    @Inject(method = "blitSky", at = @At("HEAD"), cancellable = true)
    private void metality$skipPaintedSky(RenderPass renderPass, GpuSampler sampler, CallbackInfo ci) {
        if (metality$farTerrainOrder.skipLateSky()) ci.cancel();
    }

    @Inject(method = "executeSolid", at = @At("RETURN"))
    private void metality$afterSolidWorldPass(
            ChunkSectionsToRender chunkSections,
            ChunkSectionsToRender.ImprovedFogTextures fogTextures,
            FeatureRenderDispatcher.PreparedFrame preparedFrame,
            RenderPass renderPass,
            boolean improvedFog,
            CallbackInfo ci
    ) {
        Mc263EntityShadowRecorder.setRecording(false);
    }

    @Inject(method = "executeClassicTransparency", at = @At("HEAD"), cancellable = true)
    private void metality$splitTranslucentPassForShaders(
            ChunkSectionsToRender chunkSections,
            ChunkSectionsToRender.ImprovedFogTextures fogTextures,
            FeatureRenderDispatcher.PreparedFrame preparedFrame,
            RenderPass renderPass,
            boolean improvedFog,
            CallbackInfo ci
    ) {
        // 26.4 composites the sky between solid terrain and transparency.
        Mc263IrisBridge.onOpaqueComplete();
        if (Mc263ShaderRuntime.isApertureWorldShaderActive() && !Mc263IrisBridge.isMainPassInterceptActive()) {
            Mc263ShaderRuntime.deferClassicTransparency(chunkSections, preparedFrame);
            ci.cancel();
        }
    }

    @Inject(method = "executeOutline", at = @At("HEAD"))
    private void metality$flushDeferredTranslucentPass(
            FeatureRenderDispatcher.PreparedFrame preparedFrame,
            CallbackInfo ci
    ) {
        Mc263ShaderRuntime.flushDeferredClassicTransparency(
                this.gameRenderer,
                this.textureManager,
                this.chunkLayerSampler,
                this.optionsRenderState,
                this.levelRenderState,
                this.weatherEffectRenderer,
                this.worldBorderRenderer
        );
    }

    @Inject(method = "executeOit", at = @At("HEAD"))
    private void metality$beforeOitWorldPass(
            ChunkSectionsToRender chunkSections,
            FeatureRenderDispatcher.PreparedFrame preparedFrame,
            boolean improvedFog,
            CallbackInfo ci
    ) {
        if (Mc263ShaderRuntime.isApertureWorldShaderActive() && !Mc263IrisBridge.isMainPassInterceptActive()) {
            Mc263EntityShadowRecorder.setRecording(true);
        }
    }

    @Inject(method = "executeOit", at = @At("RETURN"))
    private void metality$afterOitWorldPass(
            ChunkSectionsToRender chunkSections,
            FeatureRenderDispatcher.PreparedFrame preparedFrame,
            boolean improvedFog,
            CallbackInfo ci
    ) {
        Mc263EntityShadowRecorder.setRecording(false);
    }

    @Inject(method = "render", at = @At("RETURN"))
    private void metality$composeWorldShaders(
            GraphicsResourceAllocator allocator,
            boolean renderBlockOutline,
            CameraRenderState cameraRenderState,
            GpuBufferSlice fogBuffer,
            boolean shouldRenderHudEffects,
            CallbackInfo ci
    ) {
        if (metality$casterFrame != null) {
            metality$casterFrame.close();
            metality$shadowBuffers.endFrame();
            metality$casterFrame = null;
        }
        metality$captureFirstPersonPlayerShadow(cameraRenderState);
        // The legacy hand is part of the world G-buffer. Finish after renderItemInHand.
        if (!Mc263IrisBridge.isMainPassInterceptActive()) Mc263ShaderRuntime.executeWorldPostComposition(
                this.gameRenderer,
                this.levelRenderState,
                cameraRenderState,
                cameraRenderState.fogData.color
        );
        if (MetalityFrameProfiler.ENABLED) {
            MetalityFrameProfiler.onLevelRenderEnd();
        }
    }

    @Unique
    private void metality$prepareShadowCasters(CameraRenderState camera) {
        var casters = Mc263EntityShadowRecorder.shadowCasters();
        if (camera == null || casters.isEmpty()) return;
        Matrix4fStack modelView = RenderSystem.getModelViewStack();
        modelView.pushMatrix();
        modelView.mul(camera.viewRotationMatrix);
        try {
            PoseStack pose = new PoseStack();
            for (EntityRenderState caster : casters) {
                this.entityRenderDispatcher.submit(caster, camera, caster.x - camera.pos.x,
                        caster.y - camera.pos.y, caster.z - camera.pos.z, pose, this.metality$fpShadowStorage);
            }
            // Texture uploads must finish before the world render pass opens.
            metality$casterFrame = metality$shadowDispatcher().prepareFrame(this.metality$fpShadowStorage);
        } finally {
            modelView.popMatrix();
            casters.clear();
        }
    }

    @Unique
    private void metality$captureFirstPersonPlayerShadow(CameraRenderState cameraRenderState) {
        EntityRenderState fpState = Mc263EntityShadowRecorder.consumeFirstPersonPlayerState();
        if (fpState == null
                || cameraRenderState == null
                || !Mc263ShaderRuntime.isApertureWorldShaderActive()
                || Mc263IrisBridge.isMainPassInterceptActive()) {
            return;
        }
        RenderTarget mainTarget = this.gameRenderer.mainRenderTarget();
        if (mainTarget == null || mainTarget.getColorTextureView() == null || mainTarget.getDepthTextureView() == null) {
            return;
        }
        int beforeCount = Mc263EntityShadowRecorder.recordedCount();
        Vec3 camPos = cameraRenderState.pos;
        Matrix4fStack mvStack = RenderSystem.getModelViewStack();
        mvStack.pushMatrix();
        mvStack.mul(cameraRenderState.viewRotationMatrix);
        try {
            this.entityRenderDispatcher.submit(
                    fpState,
                    cameraRenderState,
                    fpState.x - camPos.x,
                    fpState.y - camPos.y,
                    fpState.z - camPos.z,
                    new PoseStack(),
                    this.metality$fpShadowStorage
            );
            try (FeatureRenderDispatcher.PreparedFrame fpFrame = this.featureRenderDispatcher.prepareFrame(this.metality$fpShadowStorage)) {
                Mc263EntityShadowRecorder.setShadowCaptureOnly(true);
                Mc263EntityShadowRecorder.setRecording(true);
                try (RenderPass shadowPass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(
                        () -> "MetalityFirstPersonEntityShadow", net.minecraft.client.renderer.RenderPassLayouts.COLOR_DEPTH,
                        mainTarget.getColorTextureView(),
                        Optional.empty(),
                        mainTarget.getDepthTextureView(),
                        OptionalDouble.empty()
                )) {
                    RenderSystem.bindDefaultUniforms(shadowPass);
                    FeatureRenderDispatcher.renderAllFeatures(shadowPass, fpFrame);
                } finally {
                    Mc263EntityShadowRecorder.setRecording(false);
                    Mc263EntityShadowRecorder.setShadowCaptureOnly(false);
                }
            }
        } finally {
            mvStack.popMatrix();
        }
        Mc263EntityShadowRecorder.noteFirstPersonDrawsCaptured(
                Mc263EntityShadowRecorder.recordedCount() - beforeCount
        );
    }
}
