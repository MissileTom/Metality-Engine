package dev.metality.mc263.shader;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.metality.nativebridge.MetalityFFM;
import dev.metality.nativebridge.MetalityFFM.VertexAttributeDesc;
import dev.metality.nativebridge.MetalityFFM.VertexBufferLayoutDesc;
import org.junit.jupiter.api.Test;

/** Two vertex layouts are 24 bytes long. Only their attributes tell them apart. */
class LineVertexFormatTest {
    private static final VertexBufferLayoutDesc[] STRIDE_24 = {new VertexBufferLayoutDesc(0, 24, 0)};

    @Test
    void blockOutlineReadsItsColourAndDirection() {
        int meta = Mc263IrisBridge.mapVertexFormatMeta("pipeline/lines", STRIDE_24, new VertexAttributeDesc[]{
                new VertexAttributeDesc(0, 0, 0, MetalityFFM.VTX_FLOAT3),
                new VertexAttributeDesc(1, 0, 12, MetalityFFM.VTX_UBYTE4_NORM),
                new VertexAttributeDesc(2, 0, 16, MetalityFFM.VTX_BYTE4_NORM),
                new VertexAttributeDesc(3, 0, 20, MetalityFFM.VTX_FLOAT)
        }, false);
        assertEquals(11, meta & 0xFF);
        assertEquals(6, (meta >>> 8) & 0xFF);
    }

    @Test
    void texturedColourVerticesKeepTheirLayout() {
        int meta = Mc263IrisBridge.mapVertexFormatMeta("pipeline/position_tex_color", STRIDE_24, new VertexAttributeDesc[]{
                new VertexAttributeDesc(0, 0, 0, MetalityFFM.VTX_FLOAT3),
                new VertexAttributeDesc(1, 0, 12, MetalityFFM.VTX_FLOAT2),
                new VertexAttributeDesc(2, 0, 20, MetalityFFM.VTX_UBYTE4_NORM)
        }, false);
        assertEquals(7, meta & 0xFF);
        assertEquals(6, (meta >>> 8) & 0xFF);
    }
}
