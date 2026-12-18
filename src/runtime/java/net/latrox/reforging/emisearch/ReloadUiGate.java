package net.latrox.reforging.emisearch;

import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

/**
 * One ordered UI action. The deadline bounds time waiting in the client queue.
 * Once the action starts, it must finish before the worker may resume or retry.
 * Cancelling a running FutureTask would incorrectly allow those operations to overlap.
 */
public final class ReloadUiGate {
    private ReloadUiGate() {}

    public static void run(Runnable action, BooleanSupplier onClientThread, Executor executor, long queueTimeoutMillis) {
        Objects.requireNonNull(action);
        Objects.requireNonNull(onClientThread);
        Objects.requireNonNull(executor);
        if (queueTimeoutMillis <= 0) throw new IllegalArgumentException("Positive queue timeout required");
        if (onClientThread.getAsBoolean()) {
            action.run();
            return;
        }
        if (Thread.currentThread().isInterrupted())
            throw new IllegalStateException("Interrupted before scheduling EMI search-widget update", new InterruptedException());
        Task task = new Task(action);
        executor.execute(task);
        try {
            task.done.get(queueTimeoutMillis, TimeUnit.MILLISECONDS);
        } catch (TimeoutException ex) {
            if (task.cancelBeforeStart())
                throw new IllegalStateException("Client did not begin EMI search-widget update within " + queueTimeoutMillis + " ms", ex);
            // Never release the worker while a started UI action can still mutate the widget.
            awaitStarted(task);
        } catch (InterruptedException ex) {
            try {
                if (!task.cancelBeforeStart()) awaitStarted(task);
            } finally {
                Thread.currentThread().interrupt();
            }
            throw new IllegalStateException("Interrupted while awaiting EMI search-widget update", ex);
        } catch (ExecutionException ex) {
            throw propagate(ex.getCause());
        }
    }

    private static void awaitStarted(Task task) {
        try {
            // join preserves interrupt status and cannot cancel an already executing UI action.
            task.done.join();
        } catch (CompletionException ex) {
            throw propagate(ex.getCause());
        }
    }

    private static RuntimeException propagate(Throwable cause) {
        if (cause instanceof RuntimeException runtime) return runtime;
        if (cause instanceof Error error) throw error;
        return new IllegalStateException("EMI search-widget update failed on client thread", cause);
    }

    private static final class Task implements Runnable {
        private static final int PENDING = 0, RUNNING = 1, CANCELLED = 2;
        private final AtomicInteger state = new AtomicInteger(PENDING);
        private final CompletableFuture<Void> done = new CompletableFuture<>();
        private final Runnable action;
        Task(Runnable action) { this.action = action; }
        boolean cancelBeforeStart() { return state.compareAndSet(PENDING, CANCELLED); }
        @Override public void run() {
            if (!state.compareAndSet(PENDING, RUNNING)) return;
            try {
                action.run();
                done.complete(null);
            } catch (Throwable ex) {
                done.completeExceptionally(ex);
            }
        }
    }
}
