package dev.metality.mc263;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.GpuFence;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.commands.RenderPassDescriptor;
import com.mojang.renderpearl.api.device.GpuDebugOptions;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.PolygonMode;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.RenderPassLayout;
import com.mojang.renderpearl.api.pipeline.ShaderType;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import com.mojang.renderpearl.backend.api.BackendRenderPipeline;
import com.mojang.renderpearl.frontend.FrontendGpuDevice;
import dev.metality.mc263.renderpearl.MetalDeviceBackend;
import dev.metality.mc263.renderpearl.MetalRenderPearlBackend;
import java.nio.file.Path;
import java.util.List;
import org.joml.Vector4f;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.lwjgl.util.shaderc.Shaderc;

/** The item icon atlas refreshes one slot at a time by giving its pass a render area. The other slots must survive. */
final class RenderAreaTest {
    private static final int SIZE = 32;
    private static final int RED = 0xFF0000FF, GREEN = 0xFF00FF00, BLUE = 0xFFFF0000;
    private static final RenderPass.RenderArea SLOT = new RenderPass.RenderArea(8, 4, 10, 6);

    @TempDir Path dir;
    private MetalDeviceBackend backend;
    private GpuDevice device;
    private GpuTexture color, depth;
    private GpuTextureView colorView, depthView;
    private RenderPassLayout layout;

    @BeforeEach
    void open() throws Exception {
        new MetalRenderPearlBackend(dir).loadLibrary();
        var options = new GpuDebugOptions(0, false, false, false, false);
        backend = new MetalDeviceBackend(dir, options);
        device = new FrontendGpuDevice(backend, options);
        int usage = GpuTexture.USAGE_RENDER_ATTACHMENT | GpuTexture.USAGE_TEXTURE_BINDING | GpuTexture.USAGE_COPY_SRC | GpuTexture.USAGE_COPY_DST;
        color = device.createTexture("Icons", usage, GpuFormat.RGBA8_UNORM, SIZE, SIZE, 1, 1);
        depth = device.createTexture("Icons depth", usage, GpuFormat.D32_FLOAT, SIZE, SIZE, 1, 1);
        colorView = device.createTextureView(color);
        depthView = device.createTextureView(depth);
        layout = RenderPassLayout.simple("Icon", GpuFormat.RGBA8_UNORM, 1, GpuFormat.D32_FLOAT);
        device.createCommandEncoder().clearColorAndDepthTextures(color, new Vector4f(1, 0, 0, 1), depth, 1.0);
    }

    @AfterEach
    void close() {
        colorView.close();
        depthView.close();
        color.close();
        depth.close();
        device.close();
    }

    @Test
    void clearingOneSlotKeepsTheOthers() throws Exception {
        clearSlot();
        assertSlot(GREEN, RED);
    }

    @Test
    void depthIsClearedOnlyInTheSlot() throws Exception {
        clearSlot();
        // 0.5 is above the slot's cleared 0 and below the 1 everywhere else.
        draw(null, CompareOp.GREATER_THAN, false);
        assertSlot(BLUE, RED);
    }

    @Test
    void drawingStaysInsideTheSlotEvenAfterScissorIsTurnedOff() throws Exception {
        draw(SLOT, CompareOp.ALWAYS_PASS, false);
        assertSlot(BLUE, RED);
        draw(SLOT, CompareOp.ALWAYS_PASS, true);
        assertSlot(BLUE, RED);
    }

    private void clearSlot() {
        var builder = RenderPassDescriptor.builder(() -> "Refresh icon", layout);
        builder.withAttachment(colorView, new Vector4f(0, 1, 0, 1));
        builder.withAttachment(depthView, 0.0f);
        var encoder = backend.createCommandEncoder();
        encoder.createRenderPass(builder.build(SLOT));
        encoder.submitRenderPass();
    }

    private void draw(RenderPass.RenderArea area, CompareOp compare, boolean toggleScissor) throws Exception {
        var vs = RenderPearlBackendIntegrationTest.compileGlslToSpirv("""
                #version 450
                void main() { gl_Position = vec4(gl_VertexIndex == 1 ? 3 : -1, gl_VertexIndex == 2 ? 3 : -1, 0.5, 1); }
                """, Shaderc.shaderc_vertex_shader, "full.vsh");
        var fs = RenderPearlBackendIntegrationTest.compileGlslToSpirv("""
                #version 450
                layout(location = 0) out vec4 color;
                void main() { color = vec4(0, 0, 1, 1); }
                """, Shaderc.shaderc_fragment_shader, "blue.fsh");
        BackendRenderPipeline pipeline = backend.compilePipeline(new CompiledRenderPipeline.CreateInfo(
                "Icon", List.of(RenderPearlBackendIntegrationTest.simpleSpv(ShaderType.VERTEX, vs),
                        RenderPearlBackendIntegrationTest.simpleSpv(ShaderType.FRAGMENT, fs)),
                List.of(), List.of(), List.of(), 0, new DepthStencilState(compare, false), PolygonMode.FILL, false,
                List.of(ColorTargetState.DEFAULT), PrimitiveTopology.TRIANGLES, layout.subpass(0))).finishCompile();
        var builder = RenderPassDescriptor.builder(() -> "Draw icon", layout);
        builder.withAttachment(colorView);
        builder.withAttachment(depthView);
        var encoder = backend.createCommandEncoder();
        var pass = encoder.createRenderPass(area == null ? builder.build() : builder.build(area));
        if (toggleScissor) {
            pass.enableScissor(0, 0, 2, 2);
            pass.disableScissor();
        }
        pass.setPipeline(pipeline);
        pass.draw(3, 1, 0, 0);
        encoder.submitRenderPass();
        pipeline.close();
    }

    private void assertSlot(int inside, int outside) throws Exception {
        try (GpuBuffer out = device.createBuffer(() -> "Readback", GpuBuffer.USAGE_MAP_READ | GpuBuffer.USAGE_COPY_DST,
                SIZE * SIZE * 4)) {
            var encoder = device.createCommandEncoder();
            encoder.copyTextureToBuffer(color, out, 0, 0);
            var raw = backend.createCommandEncoder();
            raw.submit();
            try (GpuFence fence = raw.createFence()) {
                assertTrue(fence.awaitCompletion(2_000_000_000L));
            }
            try (GpuBufferSlice.MappedView view = out.map(true, false)) {
                for (int y = 0; y < SIZE; y++) {
                    for (int x = 0; x < SIZE; x++) {
                        boolean in = x >= SLOT.x() && x < SLOT.x() + SLOT.width() && y >= SLOT.y() && y < SLOT.y() + SLOT.height();
                        assertEquals(Integer.toHexString(in ? inside : outside),
                                Integer.toHexString(view.data().getInt((y * SIZE + x) * 4)), x + "," + y);
                    }
                }
            }
        }
    }
}
