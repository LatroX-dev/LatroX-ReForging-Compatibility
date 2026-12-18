package net.latrox.reforging.snapshots;

import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/** A worker can wait for a fresh snapshot. The server thread never waits for the worker. */
final class TicketSnapshot<K> {
    // The provider sleeps for 500 ms between passes. One lookup serves all dimensions in a pass.
    private static final long FRESH_NANOS = TimeUnit.MILLISECONDS.toNanos(250);
    private final LongSupplier clock;
    private volatile long published;
    private volatile Map<K, LongSet> last = Map.of();
    private final AtomicBoolean pending = new AtomicBoolean();

    TicketSnapshot(LongSupplier clock) {
        this.clock = clock;
        this.published = clock.getAsLong() - FRESH_NANOS;
    }

    Map<K, LongSet> read(Thread owner, Executor server, BooleanSupplier running,
                         Supplier<Map<K, LongSet>> lookup) {
        if (!running.getAsBoolean()) return last;
        if (Thread.currentThread() == owner) return refresh(lookup);
        if (clock.getAsLong() - published < FRESH_NANOS) return last;
        // Keep at most one task queued per server during pauses or a long server tick.
        if (!pending.compareAndSet(false, true)) return last;
        var ready = new CompletableFuture<Map<K, LongSet>>();
        try {
            server.execute(() -> {
                try {
                    if (Thread.currentThread() == owner && running.getAsBoolean()) refresh(lookup);
                    ready.complete(last);
                } catch (RuntimeException failure) {
                    ready.completeExceptionally(failure);
                } finally {
                    pending.set(false);
                }
            });
        } catch (RuntimeException failure) {
            pending.set(false);
            if (running.getAsBoolean()) throw failure;
            return last;
        }
        try {
            return ready.get(1, TimeUnit.SECONDS);
        } catch (TimeoutException paused) {
            return last;
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
            return last;
        } catch (ExecutionException failure) {
            throw new IllegalStateException("Could not read forced chunk tickets", failure.getCause());
        }
    }

    private Map<K, LongSet> refresh(Supplier<Map<K, LongSet>> lookup) {
        last = Map.copyOf(lookup.get());
        published = clock.getAsLong();
        return last;
    }
}
