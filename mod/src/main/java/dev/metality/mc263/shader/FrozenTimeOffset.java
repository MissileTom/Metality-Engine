package dev.metality.mc263.shader;

/** Session-wide animation offset for Euphoria's synced time while daylight is paused. */
final class FrozenTimeOffset {
    // Euphoria's Fabric GameRuleChecker assumes time advances without a local server.
    static boolean shouldAccumulate(boolean integratedServer, boolean daylightPaused) {
        return integratedServer && daylightPaused;
    }

    private boolean started;
    private long previousNs;
    private double seconds;

    float sample(long nowNs, boolean paused) {
        if (started && paused) seconds += Math.min(.25, (nowNs - previousNs) * 1e-9);
        started = true;
        previousNs = nowNs;
        return (float) seconds;
    }
}
