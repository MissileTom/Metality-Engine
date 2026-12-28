package dev.metality.shader.legacy;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Function;
import java.util.function.Supplier;

/** One load owns its worker threads. Close joins all users of the archive and compiler. */
final class PassWorkers implements AutoCloseable {
    private final ExecutorService pool;

    PassWorkers(int threads) {
        pool = Executors.newFixedThreadPool(threads, Thread.ofPlatform().daemon()
                .name("Metality shader pass ", 1).factory());
    }

    <T, R> List<CompletableFuture<R>> submit(List<T> inputs, Function<T, R> action) {
        return inputs.stream().map(input -> CompletableFuture.supplyAsync(() -> action.apply(input), pool)).toList();
    }

    <T> Supplier<T> translate(boolean concurrent, Supplier<T> job) {
        if (!concurrent) return job;
        var future = CompletableFuture.supplyAsync(job, pool);
        return () -> result(future);
    }

    static <T> T result(CompletableFuture<T> task) {
        try {
            return task.join();
        } catch (CompletionException failed) {
            if (failed.getCause() instanceof RuntimeException cause) throw cause;
            if (failed.getCause() instanceof Error cause) throw cause;
            throw failed;
        }
    }

    @Override public void close() {
        pool.close();
    }
}
