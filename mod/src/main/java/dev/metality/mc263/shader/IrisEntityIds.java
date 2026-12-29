package dev.metality.mc263.shader;

import dev.metality.mc263.renderpearl.MetalPearlTextureView;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;

import java.util.IdentityHashMap;
import java.util.Map;

/**
 * Which entity number a pack should see for each texture. The game merges all entities that share a
 * render type into one draw, so the number cannot be set per entity, but the texture tells them apart.
 */
public final class IrisEntityIds {
    private static final int SHARED = 0, OUTSIDE = -1, MAX_VIEWS = 1024;
    private static final IrisEntityIds LEVEL = new IrisEntityIds();
    private static final Map<Object, Identifier> VIEWS = new IdentityHashMap<>();
    private static int submitting = OUTSIDE;

    private final Object2IntOpenHashMap<Identifier> byTexture = new Object2IntOpenHashMap<>();

    static int number(Map<String, Integer> pack, String entityType, boolean ownBody) {
        int number = pack.getOrDefault(entityType, 0);
        return ownBody ? pack.getOrDefault("minecraft:current_player", number) : number;
    }

    /** A texture used by two different entities, such as armour, has no single right number and keeps zero. */
    void record(Identifier texture, int number) {
        if (texture.getPath().startsWith("textures/atlas/")) return;
        if (!byTexture.containsKey(texture)) byTexture.put(texture, number);
        else if (byTexture.getInt(texture) != number) byTexture.put(texture, SHARED);
    }

    int of(Identifier texture) {
        return byTexture.getInt(texture);
    }

    public static void beginEntity(EntityRenderState state) {
        Map<String, Integer> pack = Mc263IrisBridge.entityNumbers();
        if (pack.isEmpty() || state.entityType == null) return;
        boolean ownBody = state instanceof AvatarRenderState avatar
                && Minecraft.getInstance().getCameraEntity() instanceof AbstractClientPlayer player
                && player.getId() == avatar.id;
        submitting = number(pack, BuiltInRegistries.ENTITY_TYPE.getKey(state.entityType).toString(), ownBody);
    }

    public static void endEntity() {
        submitting = OUTSIDE;
    }

    public static boolean insideEntity() {
        return submitting != OUTSIDE;
    }

    /** Called for every model of the entity being submitted. */
    public static void drawnWith(Identifier texture) {
        LEVEL.record(texture, submitting);
        if (VIEWS.size() > MAX_VIEWS) VIEWS.clear();
        VIEWS.put(Minecraft.getInstance().getTextureManager().getTexture(texture).textureView(), texture);
    }

    static int forDraw(MetalPearlTextureView view) {
        Identifier texture = view == null ? null : VIEWS.get(view);
        return texture == null ? 0 : LEVEL.of(texture);
    }

    static void reset() {
        LEVEL.byTexture.clear();
        VIEWS.clear();
        submitting = OUTSIDE;
    }
}
