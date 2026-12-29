package dev.metality.mc263.renderpearl;

import dev.metality.nativebridge.MetalityFFM;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Draws on the world target from other mods that work in screen space, such as the passes Distant Horizons uses to
 * fade and composite its far terrain. While a shader pack owns the world target every draw there goes through a pack
 * gbuffer program, which places vertices in the world. A screen quad placed that way lands next to the camera as one
 * huge triangle, so these draws are left out instead.
 */
public final class ScreenSpacePipelines {
    private static final Logger LOGGER = LoggerFactory.getLogger("Metality/ScreenSpace");
    private static final Set<String> REPORTED = ConcurrentHashMap.newKeySet();

    private ScreenSpacePipelines() {
    }

    public static boolean isScreenSpace(MetalRenderPipeline pipeline) {
        boolean placed = pipeline.usesDynamicTransforms() || pipeline.usesTerrainUniform()
                || pipeline.usesChunkSection() || pipeline.packedTerrain();
        return isScreenSpace(pipeline.name(), pipeline.attributes(), placed);
    }

    /** A position with two components and no model-view can only be a point on the screen. */
    public static boolean isScreenSpace(String name, MetalityFFM.VertexAttributeDesc[] attrs, boolean placed) {
        if (placed || attrs == null || name == null || name.startsWith("minecraft:")) {
            return false;
        }
        for (var a : attrs) {
            if (a.location() == 0 && a.bufferSlot() == 0) {
                return a.format() == MetalityFFM.VTX_FLOAT2;
            }
        }
        return false;
    }

    /** Logs each skipped pipeline once, so a missing effect can be traced to this rule. */
    public static void reportSkipped(String name) {
        if (REPORTED.add(name)) {
            LOGGER.info("Skipped screen-space draws from '{}' on the shader pack's world target; "
                    + "they are not world geometry.", name);
        }
    }
}
