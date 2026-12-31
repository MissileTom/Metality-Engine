package dev.metality.mc263.shader;

import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;

class IrisFrameGeometryTest {
    @Test void usesIndependentSunAndMoonAnglesFromTheCamera() {
        assertEquals(.25f, IrisFrameGeometry.celestialAngle(0));
        assertEquals(.75f, IrisFrameGeometry.celestialAngle(180));
        assertEquals(.75f, IrisFrameGeometry.celestialAngle(-180));
        assertEquals(1f, IrisFrameGeometry.celestialAngle(270));
        // The End camera reported both bodies at 0 degrees, viewed at a 25 degree pitch.
        var moon = IrisFrameGeometry.direction(0, 0).rotateX((float) Math.toRadians(25)).mul(100);
        assertEquals(90.630775f, moon.y, .0001f);
        assertEquals(42.261826f, moon.z, .0001f);
        var duskMoon = IrisFrameGeometry.direction(180, (float) Math.toRadians(-40));
        assertEquals(-.76604444f, duskMoon.y, .00001f);
        assertEquals(-.64278761f, duskMoon.z, .00001f);
    }

    @Test void separatesRenderDistanceFromProjectionFarPlane() {
        assertEquals(192f, IrisFrameGeometry.shaderFar(12));
        assertEquals(512f, IrisFrameGeometry.shaderFar(32));
    }

    @Test void matchesIris1125NoonFrameAndNegativeGridCoordinates() {
        var view = new Matrix4f();
        var projection = new Matrix4f();
        IrisFrameGeometry.shadow(view, projection, 192f, 0f, (float) Math.toRadians(-40), 0.5, 222.62, 8.5);
        assertEquals(-0.5f, view.m30(), 0.000001f);
        assertEquals(0.1387598f, view.m31(), 0.000001f);
        assertEquals(-0.6124944f, view.m32(), 0.000001f);
        assertEquals(0.6427876f, view.m11(), 0.000001f);
        assertEquals(-0.007810975f, projection.m22(), 0.000001f);
        assertEquals(-0.21851201f, projection.m32(), 0.000001f);
        assertEquals(-2.25f, IrisFrameGeometry.snap(-3.25));
    }

    /** Vanilla shakes the projection: projection * shake * view * (position - camera). */
    @Test void drawsLandAndChestsWhereVanillaDoesWhileTheCameraShakes() {
        var walking = new Matrix4f().translate(.08f, -.11f, 0f)
                .rotateZ((float) Math.toRadians(2)).rotateX((float) Math.toRadians(3));
        var hit = new Matrix4f().rotateY((float) Math.toRadians(-60))
                .rotateZ((float) Math.toRadians(-14)).rotateY((float) Math.toRadians(60));
        var view = new Matrix4f().rotateX(.4f).rotateY(2.1f);
        var camera = new Vector3f(10.3f, 70.6f, -4.2f);
        var chest = new Vector3f(13f, 69f, -1f);
        for (var shake : new Matrix4f[] {new Matrix4f(), walking, hit}) {
            var vanilla = new Matrix4f(shake).mul(view).transformPosition(new Vector3f(chest).sub(camera));
            var eye = IrisFrameGeometry.eyeOffset(shake, view, new Vector3f()).add(camera);

            // Chests, mobs and particles are placed from the camera, chunk sections from the shaken eye.
            var fromCamera = IrisFrameGeometry.shaken(shake, view, false, new Matrix4f())
                    .transformPosition(new Vector3f(chest).sub(camera));
            var fromEye = IrisFrameGeometry.shaken(shake, view, true, new Matrix4f())
                    .transformPosition(new Vector3f(chest).sub(eye));
            assertEquals(0f, vanilla.distance(fromCamera), 1e-4f, "chest");
            assertEquals(0f, vanilla.distance(fromEye), 1e-4f, "land");

            // The pack turns a picture position back into a world position to light it.
            var lit = IrisFrameGeometry.shaken(shake, view, true, new Matrix4f()).invert()
                    .transformPosition(new Vector3f(fromCamera)).add(eye);
            assertEquals(0f, chest.distance(lit), 1e-4f, "lighting");
        }
    }
}
