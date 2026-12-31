package dev.metality.mc263.shader;

import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3f;

/** Iris 1.12.5 frame conventions for the pinned Unbound profile. */
final class IrisFrameGeometry {
    private IrisFrameGeometry() {}

    static float celestialAngle(float degrees) {
        float shifted = degrees + 90f;
        if (shifted < 0f) shifted += 360f;
        else if (shifted > 360f) shifted -= 360f;
        return shifted / 360f;
    }

    static Vector3f direction(float degrees, float pathRadians) {
        double angle = Math.toRadians(degrees);
        float vertical = (float) Math.cos(angle);
        return new Vector3f(-(float) Math.sin(angle), vertical * (float) Math.cos(pathRadians),
                -vertical * (float) Math.sin(pathRadians));
    }

    static float shaderFar(int renderDistanceChunks) {
        return 16f * renderDistanceChunks;
    }

    // The default two-block interval uses signed remainder after float conversion.
    static float snap(double coordinate) {
        return (float) coordinate % 2f - 1f;
    }

    static void shadow(Matrix4f view, Matrix4f projection, float distance, float lightAngle,
                       float pathRotation, double x, double y, double z) {
        view.identity().rotateX((float) Math.toRadians(90))
                .rotateZ(-lightAngle).rotateX(pathRotation)
                .translate(snap(x), snap(y), snap(z));
        projection.identity().ortho(-distance, distance, -distance, distance, -100.05f, 156f, false);
    }

    /** How far view bobbing moves the eye from the camera, in world directions. */
    static Vector3f eyeOffset(Matrix4fc shake, Matrix4fc view, Vector3f out) {
        new Matrix4f(shake).invert().transformPosition(out.zero());
        return new Matrix4f(view).invert().transformDirection(out);
    }

    /**
     * View bobbing and the tilt when hurt. Vanilla shakes the projection, but packs light the scene with
     * an unshaken projection, so like Iris the shake goes into every draw's model view instead.
     *
     * @param fromEye the draw's positions already count from the shaken eye, so only the turn is left to add
     */
    static Matrix4f shaken(Matrix4fc shake, Matrix4fc modelView, boolean fromEye, Matrix4f out) {
        out.set(shake);
        if (fromEye) out.setTranslation(0f, 0f, 0f);
        return out.mul(modelView);
    }
}
