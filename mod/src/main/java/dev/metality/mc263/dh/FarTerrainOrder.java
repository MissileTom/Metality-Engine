package dev.metality.mc263.dh;

/**
 * Minecraft's improved fog paints the sky after solid terrain, wherever its own depth buffer is still empty.
 * Distant Horizons terrain has a separate depth buffer, so that late sky would cover it. Iris paints the sky first.
 */
public final class FarTerrainOrder {
    private boolean skyPainted;

    /** Start of the solid pass. */
    public void draw(boolean skyComesLate, Runnable sky, Runnable farTerrain) {
        skyPainted = false;
        if (skyComesLate) {
            sky.run();
            skyPainted = true;
        }
        farTerrain.run();
    }

    /** True once when the late sky is already painted and must be skipped. */
    public boolean skipLateSky() {
        boolean skip = skyPainted;
        skyPainted = false;
        return skip;
    }
}
