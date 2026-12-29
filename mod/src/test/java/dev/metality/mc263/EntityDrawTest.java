package dev.metality.mc263;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.mojang.renderpearl.api.device.GpuDebugOptions;
import dev.metality.backend.MetalGpuBuffer;
import dev.metality.backend.MetalGpuDevice;
import dev.metality.backend.MetalGpuTexture;
import dev.metality.mc263.renderpearl.MetalDeviceBackend;
import dev.metality.mc263.renderpearl.MetalRenderPearlBackend;
import dev.metality.mc263.shader.Mc263IrisBridge;
import dev.metality.nativebridge.MetalityFFM;
import dev.metality.shader.legacy.IrisUniformLayout;
import dev.metality.shader.legacy.LegacyIrisRuntimePack;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.joml.Matrix4f;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Since 26.4 one draw paints an enchanted item and its shimmer. The same vertices also carry the hurt and explosion tint. */
final class EntityDrawTest {
    private static final int SIZE = 16;
    private static final int[] RED = {255, 0, 0}, GREEN = {0, 255, 0}, RED_SHIMMER = {255, 0, 64}, GREEN_SHIMMER = {0, 255, 64};

    @TempDir Path dir;
    private MetalDeviceBackend backend;
    private MetalGpuDevice gpu;
    private LegacyIrisRuntimePack pack;

    @BeforeEach
    void open() throws Exception {
        new MetalRenderPearlBackend(dir).loadLibrary();
        backend = new MetalDeviceBackend(dir, new GpuDebugOptions(0, false, false, false, false));
        gpu = backend.metalDevice();
        var shaders = Files.createDirectories(dir.resolve("pack/shaders"));
        String copyUv = """
                #version 120
                varying vec2 uv;
                void main() { gl_Position = ftransform(); uv = (gl_TextureMatrix[0] * gl_MultiTexCoord0).xy; }
                """;
        Files.writeString(shaders.resolve("gbuffers_entities.vsh"), copyUv);
        Files.writeString(shaders.resolve("gbuffers_entities.fsh"), """
                #version 120
                uniform sampler2D tex;
                uniform vec4 entityColor;
                varying vec2 uv;
                void main() {
                    vec4 color = texture2D(tex, uv);
                    color.rgb = mix(color.rgb, entityColor.rgb, entityColor.a);
                    #ifdef IRIS_INLINE_GLINT
                    if (mc_hasGlint()) {
                        vec3 glint = mc_sampleGlint();
                        color.rgb += glint * glint;
                    }
                    #endif
                    gl_FragData[0] = color;
                }
                """);
        Files.writeString(shaders.resolve("final.fsh"), """
                #version 120
                uniform sampler2D colortex0;
                void main() { gl_FragColor = texelFetch(colortex0, ivec2(gl_FragCoord.xy), 0); }
                """);
        backend.publicEngine().shaders().loadPack(dir.resolve("pack"), SIZE, SIZE, 1f);
        pack = backend.publicEngine().activeLegacyPack();
    }

    @AfterEach
    void close() { backend.close(); }

    @Test
    void itemsWithShimmerUseTheItemProgram() {
        Map.of("item_cutout_glint", LegacyIrisRuntimePack.SLOT_ENTITIES,
                "item_cutout_glint_special", LegacyIrisRuntimePack.SLOT_ENTITIES,
                "item_translucent_glint", LegacyIrisRuntimePack.SLOT_ENTITIES_TRANS,
                "entity_solid_glint", LegacyIrisRuntimePack.SLOT_ENTITIES,
                "armor_cutout_no_cull_glint", LegacyIrisRuntimePack.SLOT_ENTITIES,
                "glint", LegacyIrisRuntimePack.SLOT_ARMOR_GLINT
        ).forEach((name, slot) -> assertEquals(slot, Mc263IrisBridge.mapPipelineToGbufferSlot("minecraft:pipeline/" + name), name));
    }

    @Test
    void anItemWithoutShimmerFollowsItsTextureMatrix() {
        assertPicture(draw("item_cutout", false, 0, 10), GREEN, RED);
    }

    @Test
    void shimmerMovesWithoutMovingTheItem() {
        assertPicture(draw("item_cutout_glint", false, 0, 10), RED_SHIMMER, GREEN);
    }

    @Test
    void specialShimmerHasItsOwnCoordinates() {
        assertPicture(draw("item_cutout_glint_special", true, 0, 10), RED_SHIMMER, GREEN_SHIMMER);
    }

    @Test
    void aHurtMobTurnsRed() {
        assertPicture(draw("entity_solid", false, 0, 3), new int[] {77, 178, 0}, RED);
    }

    @Test
    void anExplodingCreeperTurnsWhite() {
        assertPicture(draw("entity_solid", false, 8, 10), new int[] {102, 255, 102}, new int[] {255, 102, 102});
    }

    /** The item is red then green, the shimmer black then blue, and the texture matrix shifts by half a picture. */
    private int[][] draw(String pipeline, boolean special, int overlayU, int overlayV) {
        int words = special ? 11 : 9;
        try (var item = halves(0xFF0000FF, 0xFF00FF00);
             var shimmer = halves(0xFF000000, 0xFFFF0000);
             var out = gpu.createTexture(SIZE, SIZE, 1, MetalityFFM.FORMAT_RGBA8_UNORM,
                     MetalityFFM.TEX_USAGE_RENDER_TARGET | MetalityFFM.TEX_USAGE_SAMPLED);
             var quad = quad(special, overlayU | overlayV << 16);
             var readback = gpu.createBuffer(SIZE * SIZE * 4L, false);
             var arena = Arena.ofConfined()) {
            MemorySegment frame = arena.allocate(2192L, 16L), draw = arena.allocate(512L, 16L);
            float[] identity = new Matrix4f().get(new float[16]), shift = new Matrix4f().translation(0.5f, 0, 0).get(new float[16]);
            shift[IrisUniformLayout.GLINT_STRENGTH_ELEMENT] = 0.5f;
            for (long at = 0; at < 320; at += 64) IrisUniformLayout.writeMat4(draw, at, identity);
            IrisUniformLayout.writeMat4(draw, 320, shift);
            IrisUniformLayout.writeMat4(draw, 384, identity);
            IrisUniformLayout.writeIvec4(draw, 480, 11, 0, 0, 2 | (words << 8) | Mc263IrisBridge.glintFlags("minecraft:pipeline/" + pipeline));
            IrisUniformLayout.writeVec4(draw, 496, 1, 1, 1, 1);
            long nearest = gpu.getOrCreateSamplerEx(false, false, true, true, 1, 0f);
            gpu.beginFrame();
            pack.frameBegin(MemorySegment.NULL, SIZE, SIZE, frame);
            assertTrue(pack.gbufferBeginDraw(LegacyIrisRuntimePack.SLOT_ENTITIES, MetalityFFM.DEPTH_ALWAYS, false,
                    MetalityFFM.CULL_NONE, false, MetalityFFM.BLEND_OPAQUE, draw, quad.handle(), 0L, 0L, 0L,
                    item.handle(), nearest, 0L, 0L, shimmer.handle()));
            gpu.ffm().cmdDraw(gpu.nativeContext(), 0, 6);
            gpu.ffm().cmdEndRenderPass(gpu.nativeContext());
            pack.executeDeferred();
            pack.executeCompositeAndFinal(out.handle(), 0L);
            gpu.ffm().cmdCopyTextureToBuffer(gpu.nativeContext(), out.handle(), readback.handle(), 0L, SIZE * 4, SIZE, SIZE);
            assertTrue(gpu.waitFrameComplete(gpu.endFrame(false), 5000L));
            return new int[][] {pixel(readback, 2), pixel(readback, 13)};
        }
    }

    private static void assertPicture(int[][] actual, int[] left, int[] right) {
        assertArrayEquals(new int[][] {left, right}, actual, java.util.Arrays.deepToString(actual));
    }

    private static int[] pixel(MetalGpuBuffer buffer, int x) {
        var bytes = buffer.cpuSegment().asByteBuffer();
        int at = (SIZE / 2 * SIZE + x) * 4;
        return new int[] {bytes.get(at) & 255, bytes.get(at + 1) & 255, bytes.get(at + 2) & 255};
    }

    private MetalGpuTexture halves(int left, int right) {
        var texture = gpu.createTexture(SIZE, SIZE, 1, MetalityFFM.FORMAT_RGBA8_UNORM, MetalityFFM.TEX_USAGE_SAMPLED);
        var pixels = ByteBuffer.allocateDirect(SIZE * SIZE * 4).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < SIZE * SIZE; i++) pixels.putInt(i % SIZE < SIZE / 2 ? left : right);
        gpu.commandEncoder().writeToTexture(texture, 0, 0, 0, SIZE, SIZE, pixels.flip(), SIZE * 4);
        return texture;
    }

    private MetalGpuBuffer quad(boolean special, int overlay) {
        var data = ByteBuffer.allocateDirect(6 * 44).order(ByteOrder.LITTLE_ENDIAN);
        for (int corner : new int[] {0, 1, 2, 2, 1, 3}) {
            float u = corner & 1, v = corner >> 1;
            data.putFloat(u * 2 - 1).putFloat(v * 2 - 1).putFloat(0).putInt(-1).putFloat(u).putFloat(v).putInt(overlay).putInt(0);
            if (special) data.putFloat(0.25f).putFloat(0.5f);
            data.put((byte) 0).put((byte) 0).put((byte) 127).put((byte) 0);
        }
        var buffer = gpu.createBuffer(data.position(), true);
        buffer.writeBytes(data.flip(), 0L);
        return buffer;
    }
}
