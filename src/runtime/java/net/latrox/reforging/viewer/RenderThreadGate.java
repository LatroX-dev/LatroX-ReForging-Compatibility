package net.latrox.reforging.viewer;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.BooleanSupplier;

/** A bounded synchronous handoff; never interrupts the render thread. */
public final class RenderThreadGate {
    private RenderThreadGate() {}

    public static void run(Runnable action, BooleanSupplier onRenderThread, Executor renderExecutor, long timeoutMillis) {
        if (onRenderThread.getAsBoolean()) {
            action.run();
            return;
        }
        FutureTask<Void> task = new FutureTask<>(action, null);
        renderExecutor.execute(task);
        try {
            task.get(timeoutMillis, TimeUnit.MILLISECONDS);
        } catch (InterruptedException ex) {
            task.cancel(false);
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while preparing a render-thread JEI recipe layout", ex);
        } catch (TimeoutException ex) {
            task.cancel(false);
            throw new IllegalStateException("Render thread did not prepare the JEI recipe layout within " + timeoutMillis + " ms", ex);
        } catch (ExecutionException ex) {
            if (ex.getCause() instanceof RuntimeException runtime) throw runtime;
            if (ex.getCause() instanceof Error error) throw error;
            throw new IllegalStateException("JEI recipe layout failed on the render thread", ex.getCause());
        }
    }
}
