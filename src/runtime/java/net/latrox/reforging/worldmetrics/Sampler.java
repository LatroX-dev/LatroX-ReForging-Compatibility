package net.latrox.reforging.worldmetrics;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** A single periodic poll may be outstanding. The provider retains control of thread affinity. */
public final class Sampler<T> {
    private CompletableFuture<T> pending;
    private boolean closed;
    private int delivered;
    private int coalesced;
    private long longest;

    public synchronized void request(Supplier<CompletableFuture<T>> provider,
            Consumer<T> sink, Consumer<Throwable> report) {
        if (closed) return;
        if (pending != null) {
            coalesced++;
            return;
        }
        long started = System.nanoTime();
        try {
            var next = provider.get();
            if (next == null) return; // spark's NO_OP provider
            pending = next;
            next.whenComplete((value, error) -> finish(started, value, error, sink, report));
        } catch (RuntimeException error) {
            pending = null;
            report.accept(error);
        }
    }

    private synchronized void finish(long started, T value, Throwable error,
            Consumer<T> sink, Consumer<Throwable> report) {
        pending = null;
        if (closed) return;
        if (error != null) {
            report.accept(error);
        } else if (value != null) {
            try {
                sink.accept(value);
                longest = Math.max(longest, System.nanoTime() - started);
                delivered++;
            } catch (RuntimeException failure) {
                report.accept(failure);
            }
        }
    }

    public synchronized String close() {
        closed = true;
        if (pending != null) pending.cancel(false);
        return "World samples delivered=" + delivered + ", coalesced=" + coalesced
                + ", longest completed request (ms)=" + TimeUnit.NANOSECONDS.toMillis(longest);
    }
}
