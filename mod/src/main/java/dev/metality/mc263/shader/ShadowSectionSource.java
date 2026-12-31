package dev.metality.mc263.shader;

import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;

import java.util.List;

/** The level renderer's sections in the sun shadow map, out of the camera's view or not. */
public interface ShadowSectionSource {
    List<SectionRenderDispatcher.RenderSection> metality$casterSections();
}
