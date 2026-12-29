package dev.metality.mc263.renderpearl;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import dev.metality.nativebridge.MetalityFFM;
import org.junit.jupiter.api.Test;

/** Minecraft sends a line as four corners and six indices, like a quad. Only debug lines are real lines. */
class LineTopologyTest {
    @Test
    void wideLinesAreTriangles() {
        assertEquals(6, PrimitiveTopology.LINES.indexCount(4));
        assertEquals(MetalityFFM.TOPOLOGY_TRIANGLES, MetalFormatMapper.mapTopology(PrimitiveTopology.LINES));
    }

    @Test
    void debugLinesStayLines() {
        assertEquals(4, PrimitiveTopology.DEBUG_LINES.indexCount(4));
        assertEquals(MetalityFFM.TOPOLOGY_LINES, MetalFormatMapper.mapTopology(PrimitiveTopology.DEBUG_LINES));
        assertEquals(MetalityFFM.TOPOLOGY_LINE_STRIP, MetalFormatMapper.mapTopology(PrimitiveTopology.DEBUG_LINE_STRIP));
    }
}
