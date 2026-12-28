package dev.metality.mc263.shader;

/** Render-thread pacing for the 16 by 16 chunk material grid. */
final class MaterialSweep {
    private static final int COLUMNS = 256;
    private static final int MAX_BATCH = 16;
    private static final long PERIOD_MS = 1000;
    private long startMs;
    private int cursor;

    record Batch(int start, int end) {
        boolean complete() { return end == COLUMNS; }
    }

    void reset(long nowMs) {
        cursor = 0;
        startMs = nowMs;
    }

    Batch next(long nowMs) {
        long elapsed = Math.clamp(nowMs - startMs, 0L, PERIOD_MS);
        int due = (int) (COLUMNS * elapsed / PERIOD_MS);
        int end = Math.clamp(due, cursor, cursor + MAX_BATCH);
        var batch = new Batch(cursor, end);
        cursor = end;
        if (batch.complete()) reset(nowMs);
        return batch;
    }
}
