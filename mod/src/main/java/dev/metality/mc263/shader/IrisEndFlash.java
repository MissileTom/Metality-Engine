package dev.metality.mc263.shader;

import org.joml.Matrix4fc;
import org.joml.Quaternionf;
import org.joml.Vector3f;

final class IrisEndFlash {
    private final Quaternionf rotation = new Quaternionf();
    final Vector3f direction = new Vector3f();
    float previous;
    float current;

    void reset() {
        previous = current = 0;
        direction.zero();
    }

    void sample(Matrix4fc view, float vanillaPitch, float yaw, float intensity) {
        previous = current;
        current = intensity;
        // The same random draw gives vanilla [-60, 10] and Iris [-5, -60].
        // Before the first flash interval both angles are still uninitialised.
        float pitch = vanillaPitch == 0 && yaw == 0 ? 0 : -5 - (vanillaPitch + 60) * (55f / 70f);
        // Match Iris's quaternion rotations, including rounding near a half turn.
        float radians = (float) Math.PI / 180;
        direction.set(0, 100, 0)
                .rotate(rotation.rotationX((-90 - pitch) * radians))
                .rotate(rotation.rotationY((180 - yaw) * radians));
        view.transformDirection(direction);
    }
}
