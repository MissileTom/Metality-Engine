package dev.metality.mc263.dh;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.pipeline.IndexType;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.seibel.distanthorizons.api.DhApi;
import com.seibel.distanthorizons.api.enums.config.EDhApiDepthDirection;
import com.seibel.distanthorizons.api.enums.config.EDhApiDepthRange;
import com.seibel.distanthorizons.api.enums.config.EDhApiRenderingApi;
import com.seibel.distanthorizons.api.enums.rendering.EDhApiTerrainRenderPass;
import com.seibel.distanthorizons.api.enums.rendering.EDhApiTerrainVertexFormat;
import com.seibel.distanthorizons.api.interfaces.render.IDhApiRenderableBoxGroup;
import com.seibel.distanthorizons.api.interfaces.render.renderDef.AbstractDhApiRenderDefinition;
import com.seibel.distanthorizons.api.interfaces.render.renderDef.IDhApiAntiAliasRenderer;
import com.seibel.distanthorizons.api.interfaces.render.renderDef.IDhApiBlockTextureAtlas;
import com.seibel.distanthorizons.api.interfaces.render.renderDef.IDhApiDebugWireframeRenderer;
import com.seibel.distanthorizons.api.interfaces.render.renderDef.IDhApiFarFadeRenderer;
import com.seibel.distanthorizons.api.interfaces.render.renderDef.IDhApiFogRenderer;
import com.seibel.distanthorizons.api.interfaces.render.renderDef.IDhApiGenericRenderer;
import com.seibel.distanthorizons.api.interfaces.render.renderDef.IDhApiMetaRenderer;
import com.seibel.distanthorizons.api.interfaces.render.renderDef.IDhApiSsaoRenderer;
import com.seibel.distanthorizons.api.interfaces.render.renderDef.IDhApiTerrainRenderer;
import com.seibel.distanthorizons.api.interfaces.render.renderDef.IDhApiTestTriangleRenderer;
import com.seibel.distanthorizons.api.interfaces.render.renderDef.IDhApiVanillaFadeRenderer;
import com.seibel.distanthorizons.api.interfaces.render.renderDef.objects.IDhApiGenericObjectVertexBufferContainer;
import com.seibel.distanthorizons.api.interfaces.render.renderDef.objects.IDhApiTerrainBufferContainer;
import com.seibel.distanthorizons.api.interfaces.render.renderDef.objects.IDhApiTerrainContainerUniformBufferWrapper;
import com.seibel.distanthorizons.api.interfaces.render.renderDef.objects.IDhApiVertexBufferWrapper;
import com.seibel.distanthorizons.api.methods.events.abstractEvents.DhApiAfterDhInitEvent;
import com.seibel.distanthorizons.api.methods.events.sharedParameterObjects.DhApiEventParam;
import com.seibel.distanthorizons.api.methods.events.sharedParameterObjects.DhApiFogRenderParam;
import com.seibel.distanthorizons.api.methods.events.sharedParameterObjects.DhApiRenderParam;
import com.seibel.distanthorizons.api.objects.DhApiResult;
import com.seibel.distanthorizons.api.objects.math.DhApiMat4f;
import com.seibel.distanthorizons.api.objects.render.DhApiRenderableBox;
import com.seibel.distanthorizons.api.objects.render.IDebugBox;
import com.seibel.distanthorizons.api.objects.util.IDhApiReadOnlyList;
import dev.metality.mc263.renderpearl.MetalPearlBuffer;
import dev.metality.mc263.shader.Mc263IrisBridge;
import dev.metality.shader.legacy.LegacyIrisRuntimePack;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Distant Horizons 3.5 drawn through the shader pack, as Iris 1.12.5 does (LodRendererEvents, IrisDhRenderDefinition,
 * DHCompatInternal). DH keeps its LOD data and culling; it hands each visible LOD's buffers to this definition,
 * which draws them with dh_terrain and dh_water into the pack's gbuffers and DH depth. Only {@link DhBridge} calls this.
 */
final class MetalityDhRenderer {

    private static final Logger LOGGER = LoggerFactory.getLogger("Metality/DistantHorizons");
    private static final FarTerrainAtlas ATLAS = new FarTerrainAtlas();
    private static final Definition DEFINITION = new Definition();
    private static final float[] M16 = new float[16];

    private static final float IRIS_TERRAIN_START = 0.2f;

    private static boolean dhReady;
    private static boolean overlapSet;
    private static boolean requested;
    private static boolean applied;
    private static boolean previousInjections;
    private static boolean previousDeferred;
    private static CompletableFuture<DhApiResult<String>> pending;

    private MetalityDhRenderer() {}

    static void setupEvents() {
        DhApi.events.bind(DhApiAfterDhInitEvent.class, new DhApiAfterDhInitEvent() {
            @Override
            public void afterDistantHorizonsInit(DhApiEventParam<Void> param) {
                dhReady = true;
            }
        });
    }

    static boolean renderingEnabled() {
        return dhReady && DhApi.Delayed.configs != null && DhApi.Delayed.renderProxy != null
                && Boolean.TRUE.equals(DhApi.Delayed.configs.graphics().renderingEnabled().getValue());
    }

    static int renderDistanceBlocks() {
        if (DhApi.Delayed.configs == null) return 0;
        return DhApi.Delayed.configs.graphics().chunkRenderDistance().getValue() * 16;
    }

    static float nearPlane(float tickDelta) {
        return DhApi.Delayed.renderProxy == null ? 0.01f
                : DhApi.Delayed.renderProxy.getNearClipPlaneDistanceInBlocks(tickDelta);
    }

    /**
     * Binds this definition while the pack can draw DH, and gives DH back its own renderer otherwise.
     * As in Iris, DH's render injections are switched off so only {@link #renderLodPass} draws.
     */
    static void updateOverride(boolean draw) {
        var proxy = DhApi.Delayed.renderProxy;
        if (proxy == null || !dhReady) return;
        if (pending != null) {
            if (!pending.isDone()) return;
            DhApiResult<String> result = pending.join();
            pending = null;
            if (!result.success) {
                throw new IllegalStateException("DH refused the Metality renderer: " + result.message);
            }
            applied = requested;
            LOGGER.info("Distant Horizons renderer {}", applied ? "bound to the shader pack" : "returned to DH");
            if (!applied) {
                proxy.setDeferTransparentRendering(previousDeferred);
                proxy.setUseDhRenderInjections(previousInjections);
            }
        }
        overlapNearTerrain(applied && draw);
        if (draw == requested) return;
        requested = draw;
        if (draw) {
            previousInjections = proxy.getUseDhRenderInjections();
            previousDeferred = proxy.getDeferTransparentRendering();
            proxy.setUseDhRenderInjections(false);
            proxy.setDeferTransparentRendering(true);
            pending = proxy.setRenderDefinitionOverrideAsync(DEFINITION, "Metality");
        } else {
            pending = proxy.clearRenderDefinitionOverrideAsync();
        }
    }

    /**
     * DH starts its terrain at up to 90% of the loaded distance, measured straight ahead, so a wide view shows holes at
     * its sides. With an Iris pack loaded its automatic setting starts at 20% instead, but it only knows Iris, so
     * the same value is set here. A value the player chose stays.
     */
    private static void overlapNearTerrain(boolean draw) {
        var start = DhApi.Delayed.configs.graphics().overdrawPreventionRadius();
        boolean want = draw && start.getTrueValue() < 0f;
        if (want == overlapSet) return;
        overlapSet = want;
        boolean accepted = want ? start.setValue(IRIS_TERRAIN_START, "Metality") : start.clearValue();
        if (!accepted) LOGGER.warn("Distant Horizons refused the near terrain overlap; holes may show at the sides");
    }

    /** Asks DH to draw its visible LODs now; DH calls back into {@link Definition#terrain}. */
    static void renderLodPass(boolean translucent) {
        var proxy = DhApi.Delayed.renderProxy;
        var world = DhApi.Delayed.worldProxy;
        if (!applied || proxy == null || world == null || !world.worldLoaded()) return;
        var level = world.getSinglePlayerLevel();
        if (level == null) return;
        proxy.renderLodPass(toDh(Mc263IrisBridge.dhModelView()), toDh(Mc263IrisBridge.dhProjection()),
                Mc263IrisBridge.tickDelta(), level, translucent);
    }

    /** JOML is column-major; DH's matrix is row-major, so Iris transposes too. */
    private static DhApiMat4f toDh(Matrix4fc m) {
        var out = new DhApiMat4f(m.get(M16));
        out.transpose();
        return out;
    }

    private static void drawContainers(EDhApiTerrainRenderPass pass,
                                       IDhApiReadOnlyList<? extends IDhApiTerrainBufferContainer> containers) {
        boolean opaque = pass == EDhApiTerrainRenderPass.OPAQUE || pass == EDhApiTerrainRenderPass.OPAQUE_WITHOUT_SSAO;
        int slot = opaque ? LegacyIrisRuntimePack.SLOT_DH_TERRAIN : LegacyIrisRuntimePack.SLOT_DH_WATER;
        Vec3 camera = Minecraft.getInstance().gameRenderer.mainCamera().position();
        long atlas = ATLAS.handle();
        // Water is drawn from both sides, so only solid land can be skipped by direction.
        var view = opaque && !Mc263IrisBridge.farTerrainMoves()
                ? new FarTerrainRuns.View(new Matrix4f(Mc263IrisBridge.dhProjection()).mul(Mc263IrisBridge.dhModelView())) : null;
        int draws = 0;
        for (int i = 0; i < containers.size(); ++i) {
            IDhApiTerrainBufferContainer c = containers.get(i);
            IDhApiVertexBufferWrapper[] vbos = pass == EDhApiTerrainRenderPass.OPAQUE_WITHOUT_SSAO
                    ? c.getVboWithoutSsaoWrappers()
                    : opaque ? c.getVboOpaqueWrappers() : c.getVboTransparentWrappers();
            if (vbos == null) continue;
            var corner = c.getMinCornerBlockPos();
            // Iris DHCompatInternal: modelOffset is the LOD's corner minus the camera, in doubles first.
            float ox = (float) (corner.x - camera.x);
            float oy = (float) (corner.y - camera.y);
            float oz = (float) (corner.z - camera.z);
            for (IDhApiVertexBufferWrapper w : vbos) {
                if (!(w instanceof VertexBuffer vb) || vb.vertexCount == 0 || vb.vertices == null) continue;
                GpuBuffer indices = vb.indices;
                boolean u16 = false;
                if (indices == null) {
                    var sequential = RenderSystem.getSequentialBuffer(PrimitiveTopology.QUADS);
                    indices = sequential.getBuffer(vb.indexCount());
                    u16 = sequential.type() == IndexType.SHORT;
                }
                int ranges = 1;
                if (view == null) {
                    RANGES[0] = 0;
                    RANGES[1] = vb.vertexCount / 4;
                } else {
                    if (RANGES.length < vb.runs.maxRanges() * 2) RANGES = new int[vb.runs.maxRanges() * 2];
                    ranges = vb.runs.visible(-ox, -oy, -oz, view, RANGES);
                }
                if (ranges > 0 && Mc263IrisBridge.drawDistantHorizons(slot, handle(vb.vertices), handle(indices), u16,
                        RANGES, ranges, ox, oy, oz, atlas)) {
                    draws += ranges;
                }
            }
        }
        // Blocks and plants are two passes over the same land.
        if (pass == EDhApiTerrainRenderPass.OPAQUE_WITHOUT_SSAO) DRAW_COUNTS[0] += draws;
        else DRAW_COUNTS[opaque ? 0 : 1] = draws;
    }

    /** Draws in the last opaque and water passes, for the frame report. */
    static final int[] DRAW_COUNTS = new int[2];

    /** First quad and quad count of each run to draw, reused by every buffer. */
    private static int[] RANGES = new int[64];

    private static long handle(GpuBuffer buffer) {
        if (!(buffer instanceof MetalPearlBuffer metal)) {
            throw new IllegalStateException("Distant Horizons buffer is not a Metal buffer: " + buffer);
        }
        return metal.nativeBuffer().handle();
    }

    /** Iris IrisDhVertexBuffer: GPU buffers made and written on the render thread; freed there too. */
    static final class VertexBuffer implements IDhApiVertexBufferWrapper {
        private final String name;
        private GpuBuffer vertices;
        private GpuBuffer indices;
        private int vertexCount;
        private FarTerrainRuns runs;

        VertexBuffer(String name) {
            this.name = name;
        }

        @Override
        public void uploadVertexBuffer(ByteBuffer data, int count) {
            runs = FarTerrainRuns.scan(data, count);
            vertices = upload(vertices, data, GpuBuffer.USAGE_VERTEX);
            vertexCount = count;
        }

        @Override
        public void uploadIndexBuffer(ByteBuffer data, int count) {
            indices = upload(indices, data, GpuBuffer.USAGE_INDEX);
        }

        private GpuBuffer upload(GpuBuffer current, ByteBuffer data, int usage) {
            RenderSystem.assertOnRenderThread();
            if (data.hasRemaining() && current != null && current.size() == data.remaining()) {
                RenderSystem.getDevice().createCommandEncoder().writeToBuffer(current.slice(), data);
                return current;
            }
            if (current != null) current.close();
            return data.hasRemaining()
                    ? RenderSystem.getDevice().createBuffer(() -> name, usage | GpuBuffer.USAGE_COPY_DST, data)
                    : null;
        }

        int indexCount() {
            return vertexCount / 4 * 6;
        }

        @Override
        public int getVertexCount() {
            return vertexCount;
        }

        @Override
        public void close() {
            // The Metal device retires a buffer only after every frame that used it has finished.
            Minecraft.getInstance().execute(() -> {
                if (vertices != null) vertices.close();
                if (indices != null) indices.close();
                vertices = null;
                indices = null;
                vertexCount = 0;
                runs = null;
            });
        }
    }

    /** Iris IrisDhRenderDefinition: pack-shaded terrain, no DH post effects, no DH clouds or beacons yet. */
    static final class Definition extends AbstractDhApiRenderDefinition {
        private static final IDhApiTerrainContainerUniformBufferWrapper NO_UNIFORMS = new IDhApiTerrainContainerUniformBufferWrapper() {
            @Override public void tryUpload(IDhApiTerrainBufferContainer container) {}
            @Override public void close() {}
        };

        private final IDhApiTerrainRenderer terrain = (param, pass, containers) -> drawContainers(pass, containers);

        // DH depth is cleared when the frame begins and copied after the opaque pass, both by Metality.
        private final IDhApiMetaRenderer meta = new IDhApiMetaRenderer() {
            @Override public void runRenderPassSetup(DhApiRenderParam param) {}
            @Override public void runRenderPassCleanup(DhApiRenderParam param) {}
            @Override public void copyToMcTexture(DhApiRenderParam param) {}
            @Override public void clearDhDepthAndColorTextures(DhApiRenderParam param) {}
        };

        private final IDhApiGenericRenderer generic = new IDhApiGenericRenderer() {
            @Override public void preRender(DhApiRenderParam param) {}
            @Override public void render(DhApiRenderParam param, IDhApiRenderableBoxGroup group) {}
            @Override public void postRender(DhApiRenderParam param) {}
            @Override public void close() {}
        };

        private final IDhApiDebugWireframeRenderer debug = new IDhApiDebugWireframeRenderer() {
            @Override public void beginRenderBatch(DhApiRenderParam param) {}
            @Override public void renderBox(IDebugBox box) {}
            @Override public void endRenderBatch(DhApiRenderParam param) {}
        };

        private final IDhApiBlockTextureAtlas atlas = new IDhApiBlockTextureAtlas() {
            @Override public void writeToTexture(ByteBuffer data, int x, int y, int w, int h) { ATLAS.write(data, x, y, w, h); }
            @Override public void tryCreateOrResize(int w, int h) { ATLAS.resize(w, h); }
            @Override public void beforeWriteToTexture() {}
            @Override public void afterWriteToTexture() {}
        };

        @Override public EDhApiTerrainVertexFormat getTerrainVertexFormat() {
            return EDhApiTerrainVertexFormat.POS_META_COLOR_MATERIAL_NORMAL_TEXTURE_OFFSET;
        }
        @Override public String getName() { return "Metality"; }
        @Override public int getPriority() { return 10; }
        @Override public boolean isNativeRenderer() { return false; }
        @Override public EDhApiDepthDirection getDepthDirection() { return EDhApiDepthDirection.REVERSE_Z; }
        @Override public EDhApiDepthRange getDepthRange() { return EDhApiDepthRange.ZERO_TO_POS_ONE; }
        @Override public EDhApiRenderingApi getRenderApi() { return EDhApiRenderingApi.UNKNOWN; }
        @Override public IDhApiMetaRenderer getMetaRenderer() { return meta; }
        @Override public IDhApiTerrainRenderer getTerrainRenderer() { return terrain; }
        @Override public IDhApiGenericRenderer getGenericRenderer() { return generic; }
        @Override public IDhApiBlockTextureAtlas getTextureAtlasWrapper() { return atlas; }
        @Override public IDhApiSsaoRenderer getSsaoRenderer() { return param -> {}; }
        @Override public IDhApiFogRenderer getFogRenderer() { return (param, fog) -> {}; }
        @Override public IDhApiFarFadeRenderer getFarFadeRenderer() { return param -> {}; }
        @Override public IDhApiAntiAliasRenderer getAntiAliasRenderer() { return param -> {}; }
        @Override public IDhApiVanillaFadeRenderer getVanillaFadeRenderer() { return param -> {}; }
        @Override public IDhApiTestTriangleRenderer getTestTriangleRenderer() { return param -> {}; }
        @Override public IDhApiDebugWireframeRenderer getDebugWireframeRenderer() { return debug; }
        @Override public IDhApiVertexBufferWrapper createVboWrapper(String name) { return new VertexBuffer(name); }
        @Override public IDhApiTerrainContainerUniformBufferWrapper createLodContainerUniformWrapper() { return NO_UNIFORMS; }
        @Override public IDhApiGenericObjectVertexBufferContainer createGenericObjectVboContainer() {
            return new NoGenericObjects();
        }
    }

    /** DH's clouds and beacon beams are not drawn yet; the container only keeps the state DH asks it to. */
    static final class NoGenericObjects implements IDhApiGenericObjectVertexBufferContainer {
        private EState state = EState.NEW;
        @Override public void uploadDataToGpu() {}
        @Override public void updateCpuSideVertexData(List<DhApiRenderableBox> boxes) {}
        @Override public EState getState() { return state; }
        @Override public void setState(EState s) { state = s; }
        @Override public void close() {}
    }
}
