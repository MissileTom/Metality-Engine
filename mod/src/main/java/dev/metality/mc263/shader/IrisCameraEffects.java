package dev.metality.mc263.shader;

final class IrisCameraEffects {
    private IrisCameraEffects() {}

    static final class EyeLight {
        // Unbound uses the Iris default of ten tenths of a second.
        private static final float DECAY = (float) Math.log(2);
        private float previous;
        private boolean initialized;

        int sample(int value, float frameSeconds) {
            if (!initialized) {
                previous = value;
                initialized = true;
            } else {
                float weight = 1f - (float) Math.exp(-DECAY * frameSeconds);
                previous = (1f - weight) * previous + weight * value;
            }
            return (int) previous;
        }

        void reset() {
            initialized = false;
        }
    }

    static float fogDensity(int medium, float waterVision) {
        return medium == 1 ? .05f - waterVision * waterVision * .03f : 0f;
    }

    static float mood(float current) {
        return Math.clamp(current, 0f, 1f);
    }
}
