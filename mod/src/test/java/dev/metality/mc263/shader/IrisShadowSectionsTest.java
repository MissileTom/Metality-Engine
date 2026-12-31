package dev.metality.mc263.shader;

import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IrisShadowSectionsTest {
    private static final float DISTANCE = 128f;
    /** Looks north, along negative z. */
    private static final Matrix4f NORTH = new Matrix4f();
    private static final Matrix4f PROJECTION = new Matrix4f().perspective((float) Math.toRadians(70), 16 / 9f, .05f, 512f);

    private static Matrix4f shadowView(Vector3f sun) {
        return new Matrix4f().lookAlong(new Vector3f(sun).negate(), new Vector3f(0, 0, 1));
    }

    private static IrisShadowSections looking(Matrix4f view, Vector3f sun) {
        var sections = new IrisShadowSections();
        sections.set(PROJECTION, view, shadowView(sun), DISTANCE);
        return sections;
    }

    @Test
    void aTowerBehindThePlayerStillShadesTheGroundAhead() {
        var sections = looking(NORTH, new Vector3f(0, 1, 1).normalize());
        assertTrue(sections.casts(0, 40, 30));
    }

    @Test
    void whatShadesOnlyPlacesOutOfViewIsLeftOut() {
        var sections = looking(NORTH, new Vector3f(0, 1, -1).normalize());
        assertFalse(sections.casts(0, 10, 60));
    }

    @Test
    void nothingBeyondThePacksShadowMapIsDrawn() {
        var sections = looking(NORTH, new Vector3f(1, 1, 0).normalize());
        assertTrue(sections.casts(0, 0, -100));
        assertFalse(sections.casts(0, 0, -150));
    }

    @Test
    void noSectionThatShadesSomethingInViewIsMissed() {
        var random = new Random(26_4_1);
        int outOfView = 0;
        for (int round = 0; round < 400; round++) {
            var view = new Matrix4f().rotateX((random.nextFloat() - .5f) * 3f).rotateY(random.nextFloat() * 6.28f);
            var sun = new Vector3f(random.nextFloat() - .5f, .05f + random.nextFloat(), random.nextFloat() - .5f).normalize();
            var sections = looking(view, sun);
            var clip = new Matrix4f(PROJECTION).mul(view);
            var light = shadowView(sun);
            for (int i = 0; i < 100; i++) {
                var centre = new Vector3f(random.nextInt(-10, 11) * 16, random.nextInt(-6, 7) * 16, random.nextInt(-10, 11) * 16);
                var corner = new Vector3f(random.nextFloat(-8, 8), random.nextFloat(-8, 8), random.nextFloat(-8, 8)).add(centre);
                boolean shadesView = false;
                for (int step = 0; step <= 200 && !shadesView; step++) {
                    var lit = new Vector3f(sun).mul(-step).add(corner);
                    var inMap = light.transformPosition(lit, new Vector3f());
                    shadesView = Math.abs(inMap.x) < DISTANCE && Math.abs(inMap.y) < DISTANCE && inView(clip, lit);
                }
                if (!shadesView) continue;
                if (!inView(clip, centre)) outOfView++;
                assertTrue(sections.casts(centre.x, centre.y, centre.z), "missed " + centre + " with the sun at " + sun);
            }
        }
        assertTrue(outOfView > 1000, "only " + outOfView + " casters were out of view");
    }

    private static boolean inView(Matrix4f clip, Vector3f point) {
        var at = clip.transform(new Vector4f(point, 1));
        return at.w > 0 && Math.abs(at.x) < at.w && Math.abs(at.y) < at.w;
    }
}
