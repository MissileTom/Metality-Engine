package dev.metality.mc263.dh;

import dev.metality.shader.legacy.DistantHorizonsSupport;
import dev.metality.shader.legacy.LegacyIrisRuntimePack;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Distant Horizons as an optional mod. This class holds no DH types, so it loads without DH; everything that
 * touches DH lives in {@link MetalityDhRenderer} and is reached only when DH is present. Any error from DH's
 * API (a different 3.x, a linkage error, a failed override) turns DH drawing off for the session with one
 * ERROR line and one chat line, and the shader pack carries on without far terrain.
 */
public final class DhBridge {

    private static final Logger LOGGER = LoggerFactory.getLogger("Metality/DistantHorizons");
    private static final boolean PRESENT = FabricLoader.getInstance().isModLoaded("distanthorizons");
    private static volatile boolean broken;
    private static boolean noticeShown;
    private static long lastFrameError;

    private DhBridge() {}

    public static boolean present() {
        return PRESENT && !broken;
    }

    public static void init() {
        if (!PRESENT) return;
        guard("setup", MetalityDhRenderer::setupEvents);
    }

    /** DH is loaded and its own rendering setting is on: the pack should be prepared with DH programs. */
    public static boolean renderingEnabled() {
        if (!present()) return false;
        try {
            return MetalityDhRenderer.renderingEnabled();
        } catch (Throwable t) {
            fail("reading DH settings", t);
            return false;
        }
    }

    /**
     * Once per client tick, outside drawing. Keeps {@link DistantHorizonsSupport} equal to DH's rendering
     * setting and reloads the pack when it changes, as Iris does, then binds or clears the render override.
     */
    public static void tick(LegacyIrisRuntimePack pack, Runnable reloadPack) {
        if (!PRESENT) return;
        deliverNotice();
        boolean want = renderingEnabled();
        if (want != DistantHorizonsSupport.active()) {
            DistantHorizonsSupport.setActive(want);
            LOGGER.info("Distant Horizons rendering is {}; reloading the shader pack", want ? "on" : "off");
            reloadPack.run();
            return;
        }
        if (broken) return;
        boolean draw = want && pack != null && pack.hasDhTerrain();
        if (want && pack != null && !pack.hasDhTerrain() && !noticeShown) {
            notice("The shader pack has no dh_terrain program, so far terrain from Distant Horizons is not drawn.");
        }
        guard("binding the DH renderer", () -> MetalityDhRenderer.updateOverride(draw));
    }

    public static float nearPlane(float tickDelta) {
        if (!present()) return 0.01f;
        try {
            return MetalityDhRenderer.nearPlane(tickDelta);
        } catch (Throwable t) {
            fail("reading the DH near plane", t);
            return 0.01f;
        }
    }

    /** Iris DHCompat: chunk render distance in blocks. */
    public static int renderDistanceBlocks() {
        if (!present()) return 0;
        try {
            return MetalityDhRenderer.renderDistanceBlocks();
        } catch (Throwable t) {
            fail("reading the DH render distance", t);
            return 0;
        }
    }

    /** Iris DHCompat: (render distance in blocks + 512) * sqrt(2). */
    public static float farPlane() {
        return (float) ((renderDistanceBlocks() + 512) * Math.sqrt(2.0));
    }

    /** Draws DH's opaque LODs through dh_terrain. Called after the shadow pass and before vanilla opaque terrain. */
    public static void renderOpaque(LegacyIrisRuntimePack pack) {
        renderPass(pack, false);
    }

    /** Draws DH's water through dh_water. Called after the deferred passes and before vanilla translucents. */
    public static void renderTranslucent(LegacyIrisRuntimePack pack) {
        if (pack != null && pack.hasDhWater()) renderPass(pack, true);
    }

    /** Far terrain is drawn through this pack. */
    public static boolean draws(LegacyIrisRuntimePack pack) {
        return present() && pack != null && pack.hasDhTerrain() && DistantHorizonsSupport.active();
    }

    private static void renderPass(LegacyIrisRuntimePack pack, boolean translucent) {
        if (!draws(pack)) return;
        try {
            MetalityDhRenderer.renderLodPass(translucent);
            if (!translucent) pack.dhSnapshotOpaque();
        } catch (Throwable t) {
            // Composite passes must not read half a DH frame: far depth means "no DH terrain here".
            pack.dhClearDepth();
            long now = System.nanoTime();
            if (now - lastFrameError > 60_000_000_000L) {
                lastFrameError = now;
                LOGGER.error("Distant Horizons {} pass failed; this frame has no far terrain", translucent ? "water" : "terrain", t);
            }
        }
    }

    private static void guard(String what, Runnable action) {
        try {
            action.run();
        } catch (Throwable t) {
            fail(what, t);
        }
    }

    private static void fail(String what, Throwable t) {
        if (broken) return;
        broken = true;
        LOGGER.error("Distant Horizons support turned off after an error while {}. Far terrain will not be drawn.", what, t);
        notice("Distant Horizons far terrain is off: " + what + " failed. See the log.");
    }

    /** One chat line per session, held until a player exists to see it. */
    private static void notice(String text) {
        if (noticeShown) return;
        noticeShown = true;
        pendingNotice = text;
        deliverNotice();
    }

    private static void deliverNotice() {
        var mc = Minecraft.getInstance();
        if (pendingNotice != null && mc != null && mc.player != null) {
            mc.player.sendSystemMessage(Component.literal("[Metality] " + pendingNotice));
            pendingNotice = null;
        }
    }

    private static String pendingNotice;
}
