package dev.metality.mc263.shader;

/** Chooses faces that Sodium lights by blending the samples inside and outside the block. */
public final class IrisInsetFace {
    private static final int PARALLEL = 2;
    private static final int ON_BOUNDARY = 4;

    private IrisInsetFace() {}

    /**
     * A parallel face set back from the block boundary, such as the top of a dirt path.
     * Vanilla samples only beside the block, which darkens edges next to full neighbours.
     */
    public static boolean blends(int geometryFlags, boolean fullCollisionCube) {
        return (geometryFlags & ON_BOUNDARY) == 0 && (geometryFlags & PARALLEL) != 0 && !fullCollisionCube;
    }
}
