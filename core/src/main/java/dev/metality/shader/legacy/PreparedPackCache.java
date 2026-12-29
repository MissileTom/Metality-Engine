package dev.metality.shader.legacy;

import dev.metality.shader.legacy.LegacyIrisPackLoader.PreparedPack;
import java.io.IOException;
import java.nio.file.FileVisitOption;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.FileVisitResult;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Supplier;

/**
 * Preprocessed shader text for the dimensions of one pack. It holds no Metal objects, textures or
 * per-frame state, so a return visit still builds a clean pipeline.
 */
public final class PreparedPackCache {
    /** Files are compared by path, size and time, so an edited pack is read again. */
    private record Stamp(long size, long modifiedNs) {}

    /** Distant Horizons changes macros and programs, so text prepared with it on is a different entry. */
    private record Key(Path pack, Map<String, String> options, int dimension, boolean distantHorizons,
                       Map<String, Stamp> files) {}

    private static final int DIMENSIONS = 3;
    private final LinkedHashMap<Key, PreparedPack> entries = new LinkedHashMap<>(8, .75f, true);
    private int epoch;

    PreparedPack resolve(Path pack, Map<String, String> options, int dimension,
                         Supplier<PreparedPack> prepare) throws IOException {
        var key = new Key(pack, options == null ? Map.of() : Map.copyOf(options), dimension,
                DistantHorizonsSupport.active(), stamps(pack));
        int started;
        synchronized (this) {
            var hit = entries.get(key);
            if (hit != null) return hit;
            started = epoch;
        }
        // A failure leaves nothing behind. The lock is free while the text is prepared.
        var fresh = prepare.get();
        synchronized (this) {
            var other = entries.get(key);
            if (other != null) return other;
            if (started == epoch) {
                entries.put(key, fresh);
                while (entries.size() > DIMENSIONS) entries.pollFirstEntry();
            }
        }
        return fresh;
    }

    public synchronized void clear() {
        entries.clear();
        epoch++;
    }

    private static Map<String, Stamp> stamps(Path pack) throws IOException {
        var out = new TreeMap<String, Stamp>();
        Files.walkFileTree(pack, EnumSet.of(FileVisitOption.FOLLOW_LINKS), Integer.MAX_VALUE, new SimpleFileVisitor<>() {
            @Override public FileVisitResult visitFile(Path file, BasicFileAttributes a) {
                out.put(pack.relativize(file).toString(),
                        new Stamp(a.size(), a.lastModifiedTime().to(java.util.concurrent.TimeUnit.NANOSECONDS)));
                return FileVisitResult.CONTINUE;
            }

            @Override public FileVisitResult visitFileFailed(Path file, IOException e) {
                // A broken link must not stop a pack that never reads it.
                out.put(pack.relativize(file).toString(), new Stamp(-1, 0));
                return FileVisitResult.CONTINUE;
            }
        });
        return out;
    }
}
