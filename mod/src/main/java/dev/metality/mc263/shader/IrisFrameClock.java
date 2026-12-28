package dev.metality.mc263.shader;

/** Iris 1.12.5 accumulates whole milliseconds per frame, independent of world ticks. */
final class IrisFrameClock {
    private boolean started;
    private int frame;
    private long previousNs;
    private float elapsed, delta;

    void reset() {
        started = false;
        frame = 0;
        elapsed = delta = 0f;
    }

    void begin(long nowNs) {
        // Iris 1.12.5 wraps the frame index separately from the one-hour timer.
        frame = (frame + 1) % 720_720;
        delta = started ? ((nowNs - previousNs) / 1_000_000L) / 1000f : 0f;
        previousNs = nowNs;
        started = true;
        elapsed += delta;
        if (elapsed >= 3600f) elapsed = 0f;
    }

    int frame() { return frame; }
    float elapsed() { return elapsed; }
    float delta() { return delta; }
}
