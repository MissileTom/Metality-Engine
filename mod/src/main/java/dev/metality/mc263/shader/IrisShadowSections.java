package dev.metality.mc263.shader;

import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3f;
import org.joml.Vector4f;

import java.util.function.LongPredicate;

/**
 * Which 16-block sections are drawn into the sun shadow map: every one whose shadow can land in view.
 * The camera's own list is not enough. A tower behind the player still shades the ground ahead.
 */
public final class IrisShadowSections {
    /** Half a section, plus a block for the eye moving with view bobbing. */
    private static final float REACH = 9f;

    private final Vector4f[] sides = {new Vector4f(), new Vector4f(), new Vector4f(), new Vector4f()};
    private final Matrix4f shadowView = new Matrix4f();
    private final Vector3f shadowFalls = new Vector3f();
    private final Vector3f inMap = new Vector3f();
    private float distance;

    public void set(Matrix4fc projection, Matrix4fc view, Matrix4fc shadowView, float distance) {
        Matrix4f clip = new Matrix4f(projection).mul(view);
        for (int side = 0; side < sides.length; side++) clip.frustumPlane(side, sides[side]);
        this.shadowView.set(shadowView);
        shadowFalls.set(-shadowView.m02(), -shadowView.m12(), -shadowView.m22());
        this.distance = distance;
    }

    /** @param x the middle of the section, counted from the camera, as are {@code y} and {@code z} */
    public boolean casts(float x, float y, float z) {
        float across = REACH * (Math.abs(shadowView.m00()) + Math.abs(shadowView.m10()) + Math.abs(shadowView.m20()));
        float along = REACH * (Math.abs(shadowView.m01()) + Math.abs(shadowView.m11()) + Math.abs(shadowView.m21()));
        shadowView.transformPosition(x, y, z, inMap);
        if (Math.abs(inMap.x) > distance + across || Math.abs(inMap.y) > distance + along) return false;
        for (Vector4f side : sides) {
            // The shadow heads into view across this side, however far off the section is.
            if (side.x * shadowFalls.x + side.y * shadowFalls.y + side.z * shadowFalls.z > 0f) continue;
            float nearest = side.x * x + side.y * y + side.z * z + side.w
                    + REACH * (Math.abs(side.x) + Math.abs(side.y) + Math.abs(side.z));
            if (nearest < 0f) return false;
        }
        return true;
    }

    /**
     * Whether the sun is always stopped before it gets to a section, as in caves and deep ground.
     *
     * @param dark true for sections without any daylight
     */
    public static boolean buried(long section, LongPredicate dark) {
        if (!dark.test(section)) return false;
        // The sun can still reach the outer face of a solid section, from the air beside it.
        for (Direction side : Direction.values()) {
            if (!dark.test(SectionPos.offset(section, side))) return false;
        }
        return true;
    }
}
