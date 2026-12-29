package dev.metality.shader.legacy;

/**
 * Lets background work into the native translator until it is closed. Closing waits only for the
 * translation in progress, never for plain text work, so quitting stays quick.
 */
public final class WarmUpGate {
    private volatile boolean open = true;

    synchronized boolean run(Runnable translation) {
        if (!open) return false;
        translation.run();
        return true;
    }

    public void close() {
        open = false; // set first, so the worker cannot take the lock again before this thread does
        synchronized (this) {
            // The translation in progress has ended.
        }
    }
}
