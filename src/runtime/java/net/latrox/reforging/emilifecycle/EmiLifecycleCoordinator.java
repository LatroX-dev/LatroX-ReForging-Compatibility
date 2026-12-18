package net.latrox.reforging.emilifecycle;

import dev.emi.emi.jemi.JemiPlugin;
import dev.emi.emi.runtime.EmiReloadManager;
import dev.emi.emi.screen.EmiScreenManager;
import dev.emi.emi.search.EmiSearch;
import dev.emi.emi.config.EmiConfig;
import dev.emi.emi.screen.widget.EmiSearchWidget;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import mezz.jei.api.runtime.IJeiRuntime;
import mezz.jei.api.gui.builder.IRecipeLayoutBuilder;
import mezz.jei.api.recipe.IFocusGroup;
import mezz.jei.api.recipe.category.IRecipeCategory;
import net.latrox.reforging.emilifecycle.mixin.ReloadManagerAccess;
import net.latrox.reforging.viewer.JemiLayoutCompat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.item.crafting.RecipeMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Serial ownership of native EMI reload work, with cooperative generation cancellation. */
public final class EmiLifecycleCoordinator {
    // Class initialization deliberately captures no Minecraft, EMI or JEI singleton.
    private static final Object LOCK = new Object();
    private static final Logger LOG = LoggerFactory.getLogger("ReForgingEmiLifecycle");
    private static final ThreadLocal<Session> SESSION = new ThreadLocal<>();
    private static ExecutorService executor;
    private static long generation;
    private static Request pending;
    private static Runnable nativeWork;
    private static boolean drainScheduled;
    private static Session active;
    private static volatile ClientLevel pendingLevel;
    private static boolean resourcesReady;
    private static Object readyConnection;
    private static volatile BooleanSupplier recipeMapProbe;

    private EmiLifecycleCoordinator() {}

    /** Supports both PF-EMI 2.0 (EmiPort.getRecipeMap) and SEMI 1.1.24 (ProxyRecipeManager.isAvailable). */
    public static boolean isRecipeMapAvailable() {
        BooleanSupplier probe = recipeMapProbe;
        if (probe == null) {
            probe = resolveRecipeMapProbe();
            recipeMapProbe = probe;
        }
        return probe.getAsBoolean();
    }

    private static BooleanSupplier resolveRecipeMapProbe() {
        MethodHandles.Lookup lookup = MethodHandles.publicLookup();
        try {
            Class<?> emiPort = Class.forName("dev.emi.emi.EmiPort");
            MethodHandle getRecipeMap = lookup.findStatic(emiPort, "getRecipeMap", MethodType.methodType(RecipeMap.class));
            return () -> {
                try {
                    return (RecipeMap) getRecipeMap.invokeExact() != null;
                } catch (RuntimeException | Error error) {
                    throw error;
                } catch (Throwable failure) {
                    throw new IllegalStateException("PF-EMI EmiPort.getRecipeMap failed", failure);
                }
            };
        } catch (ClassNotFoundException | NoSuchMethodException | IllegalAccessException ignored) {
            // Fall back to SEMI 1.1.24 ProxyRecipeManager.
        }
        try {
            Class<?> proxy = Class.forName("dev.emi.emi.runtime.ProxyRecipeManager");
            MethodHandle isAvailable = lookup.findStatic(proxy, "isAvailable", MethodType.methodType(boolean.class));
            return () -> {
                try {
                    return (boolean) isAvailable.invokeExact();
                } catch (RuntimeException | Error error) {
                    throw error;
                } catch (Throwable failure) {
                    throw new IllegalStateException("SEMI ProxyRecipeManager.isAvailable failed", failure);
                }
            };
        } catch (ClassNotFoundException | NoSuchMethodException | IllegalAccessException missing) {
            throw new IllegalStateException("Neither PF-EMI EmiPort.getRecipeMap nor SEMI ProxyRecipeManager.isAvailable is available", missing);
        }
    }

    /** Called instead of the reviewed native clear/reload thread starters. */
    public static void request(boolean clear, Runnable work) {
        synchronized (LOCK) {
            nativeWork = work;
            pending = new Request(++generation, clear, work, 0);
            if (clear) {
                // Native clear/reload starters retain the original manager monitor.
                ReloadManagerAccess.reforging$setLoadedResourcesMask(0);
                resourcesReady = false;
                readyConnection = null;
                pendingLevel = null;
            }
            ReloadManagerAccess.reforging$setStatus(clear ? 0 : 1);
            if (clear) EmiReloadManager.reloadWorry = Long.MAX_VALUE;
            scheduleLocked();
        }
    }

    /** Client lifecycle notification: invalidate first, then clear on the same worker queue. */
    public static void invalidate() {
        synchronized (LOCK) {
            ++generation;
            // A lifecycle event may precede the first EMI load. Do not initialize EMI then.
            if (nativeWork == null) return;
            pending = new Request(generation, true, nativeWork, 0);
            ReloadManagerAccess.reforging$setStatus(0);
            EmiReloadManager.reloadWorry = Long.MAX_VALUE;
            scheduleLocked();
        }
    }

    /** JEI can replace its runtime without a world unload, e.g. on a resource reload. */
    public static void runtimeAvailable() {
        Minecraft client = Minecraft.getInstance();
        if (client.level != null && isReady(client) && isRecipeMapAvailable()) EmiReloadManager.reload();
    }

    /** Called only from the original tags+recipes mask==3 branches, not merely map availability. */
    public static void resourcesReady() {
        synchronized (LOCK) {
            resourcesReady = true;
            readyConnection = Minecraft.getInstance().getConnection();
        }
    }

    private static boolean isReady(Minecraft client) {
        synchronized (LOCK) {
            Object connection = client.getConnection();
            if (!resourcesReady || connection == null) return false;
            // A synchronization callback can precede the playable ClientLevel assignment.
            if (readyConnection == null) readyConnection = connection;
            return readyConnection == connection;
        }
    }

    public static void worldLoaded(ClientLevel level) {
        pendingLevel = level;
    }

    /** Level.Load can precede Minecraft.level assignment; wait for a real client tick. */
    public static void clientTick() {
        ClientLevel expected = pendingLevel;
        if (expected == null) return;
        Minecraft client = Minecraft.getInstance();
        if (client.level == expected && isReady(client) && isRecipeMapAvailable()) {
            pendingLevel = null;
            EmiReloadManager.reload();
        } else if (client.level != null && client.level != expected) {
            pendingLevel = null;
        }
    }

    private static void scheduleLocked() {
        if (drainScheduled) return;
        if (executor == null) executor = Executors.newSingleThreadExecutor(task -> {
            Thread thread = new Thread(task, "ReForging EMI lifecycle");
            thread.setDaemon(true);
            return thread;
        });
        drainScheduled = true;
        executor.execute(EmiLifecycleCoordinator::drain);
    }

    private static void drain() {
        // Only this serial executor runs native work. A new task cannot enter while the old
        // task is still unwinding, even if a request arrives during final ownership cleanup.
        while (true) {
            Session session;
            synchronized (LOCK) {
                if (pending == null) {
                    active = null;
                    ReloadManagerAccess.reforging$setThread(null);
                    drainScheduled = false;
                    return;
                }
                Request request = pending;
                pending = null;
                session = new Session(request);
                active = session;
                ReloadManagerAccess.reforging$setThread(Thread.currentThread());
                ReloadManagerAccess.reforging$setClear(request.clear());
                ReloadManagerAccess.reforging$setRestart(false);
                ReloadManagerAccess.reforging$setStatus(request.clear() ? 0 : 1);
            }
            SESSION.set(session);
            try {
                if (!session.request.clear()) {
                    session.level = Minecraft.getInstance().level;
                    checkpoint();
                }
                session.request.work().run();
            } catch (Cancelled cancelled) {
                // The only expected abort is our own signal for this invalidated job.
                if (cancelled.session != session) {
                    fail(session, cancelled);
                } else {
                    synchronized (LOCK) {
                        // A checked world/runtime reference can change before its event arrives.
                        // Ensure partial data is cleared instead of leaving status=loading forever.
                        if (session.request.generation() == generation) invalidate();
                    }
                }
            } catch (Throwable failure) {
                // Genuine failures stay visible; NPEs are never relabelled as cancellation.
                fail(session, failure);
            } finally {
                SESSION.remove();
                synchronized (LOCK) {
                    if (active != session) throw new IllegalStateException("EMI worker ownership changed");
                    if (session.request.generation() == generation && pending == null
                            && ReloadManagerAccess.reforging$getStatus() == -1
                            && session.request.attempt() < 3) {
                        pending = new Request(generation, session.request.clear(), session.request.work(),
                                session.request.attempt() + 1);
                    }
                    active = null;
                }
            }
        }
    }

    private static void fail(Session session, Throwable failure) {
        LOG.error("EMI reload failed in generation {}", session.request.generation(), failure);
        synchronized (LOCK) {
            if (active == session && session.request.generation() == generation)
                ReloadManagerAccess.reforging$setStatus(-1);
        }
    }

    public static void checkpoint() {
        Session session = SESSION.get();
        if (session == null) return;
        check(session);
    }

    private static void check(Session session) {
        synchronized (LOCK) {
            if (active != session || session.request.generation() != generation) throw new Cancelled(session);
        }
        if (!session.request.clear() && (session.level == null || Minecraft.getInstance().level != session.level))
            throw new Cancelled(session);
        IJeiRuntime bound = session.runtime;
        if (bound != null && JemiPlugin.runtime != bound) throw new Cancelled(session);
    }

    /** A single checked local reference closes the check-then-null field read window. */
    public static ClientLevel level(Minecraft client) {
        Session session = SESSION.get();
        ClientLevel level = client.level;
        if (session == null) return level;
        check(session);
        if (level == null || level != session.level) throw new Cancelled(session);
        return level;
    }

    /** StackList builds creative-tab parameters before queuing its client supplier. */
    public static LocalPlayer player(Minecraft client) {
        Session session = SESSION.get();
        LocalPlayer player = client.player;
        if (session == null) return player;
        check(session);
        if (player == null) throw new Cancelled(session);
        // LocalPlayer.connection is final in the reviewed native version.
        return player;
    }

    public static IJeiRuntime runtime() {
        Session session = SESSION.get();
        IJeiRuntime runtime = JemiPlugin.runtime;
        if (session == null) return runtime;
        check(session);
        if (runtime == null || (session.runtime != null && session.runtime != runtime)) throw new Cancelled(session);
        session.runtime = runtime;
        return runtime;
    }

    /** Replaces only the first read in JEMI's otherwise unbounded runtime wait. */
    public static IJeiRuntime awaitRuntime() {
        if (SESSION.get() == null) return JemiPlugin.runtime;
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
        while (true) {
            checkpoint();
            if (JemiPlugin.runtime != null) return runtime();
            if (System.nanoTime() >= deadline) throw new WaitFailure("JEI runtime did not become available within 20 seconds");
            try {
                Thread.sleep(25);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new WaitFailure("EMI runtime wait interrupted", interrupted);
            }
        }
    }

    /** Existing native catch boundaries must not log or swallow our control-flow signals. */
    public static void rethrowControlSignal(Throwable failure) {
        if (failure instanceof Cancelled cancelled) throw cancelled;
        if (failure instanceof WaitFailure timeout) throw timeout;
    }

    /** The native secondary index must finish before the owning reload job can release data. */
    public static void runRecipeIndex(Thread thread) {
        if (SESSION.get() == null) {
            thread.start();
            return;
        }
        checkpoint();
        thread.run();
        checkpoint();
    }

    /** Native search temporarily changes this preference without its own finally block. */
    public static void bakeSearch() {
        boolean appendModId = EmiConfig.appendItemModId;
        try {
            checkpoint();
            EmiSearch.bake();
        } finally {
            EmiConfig.appendItemModId = appendModId;
        }
    }

    /** Replaces StackList.reload's submit(...).join(), whose queued task can be lost on disconnect. */
    public static <T> T loadCreativeGroups(Minecraft client, Supplier<T> supplier) {
        if (SESSION.get() == null) return client.submit(supplier).join();
        return runClientTask(client, supplier, "creative-group task");
    }

    /** Extends the published layout-thread fix only while a native reload owns the call. */
    public static <T> void setRecipeLayout(IRecipeCategory<T> category, IRecipeLayoutBuilder builder,
            T recipe, IFocusGroup focuses) {
        if (SESSION.get() == null) {
            JemiLayoutCompat.setRecipe(category, builder, recipe, focuses);
            return;
        }
        checkpoint();
        if (JemiLayoutCompat.needsRenderThread(category.getClass().getName())
                && !Minecraft.getInstance().isSameThread()) {
            runClientTask(Minecraft.getInstance(), () -> {
                category.setRecipe(builder, recipe, focuses);
                checkpoint();
                return null;
            }, "JEI recipe layout");
        } else {
            category.setRecipe(builder, recipe, focuses);
            checkpoint();
        }
    }

    private static <T> T runClientTask(Minecraft client, Supplier<T> supplier, String label) {
        Session session = SESSION.get();
        if (session == null) throw new IllegalStateException("EMI worker client task has no lifecycle owner");
        check(session);
        ClientTask<T> task = new ClientTask<>(session, supplier);
        client.execute(task);
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        Throwable deferred = null;
        boolean interrupted = false;
        try {
            while (true) {
                if (deferred == null) {
                    try {
                        check(session);
                    } catch (Cancelled cancelled) {
                        deferred = cancelled;
                        task.cancelQueued(cancelled);
                    }
                    if (deferred == null && System.nanoTime() >= deadline) {
                        WaitFailure timeout = new WaitFailure("EMI " + label + " did not start within 10 seconds");
                        if (task.cancelQueued(timeout)) deferred = timeout;
                    }
                }
                try {
                    T value = task.done.get(25, TimeUnit.MILLISECONDS);
                    if (deferred != null) rethrowControlSignal(deferred);
                    check(session);
                    return value;
                } catch (TimeoutException waiting) {
                    // A running native supplier retains this generation's ownership until
                    // it finishes. It must not overlap a subsequent clear/reload job.
                } catch (InterruptedException interruption) {
                    interrupted = true;
                    deferred = new WaitFailure("EMI " + label + " wait interrupted", interruption);
                    task.cancelQueued(deferred);
                } catch (java.util.concurrent.ExecutionException failure) {
                    Throwable cause = failure.getCause();
                    rethrowControlSignal(cause);
                    // Genuine supplier failures stay visible even if cancellation also arrived.
                    // Preserve native per-recipe recovery: a category defect is not a
                    // lifecycle timeout and must not turn into a whole-index retry.
                    if (cause instanceof RuntimeException runtime) throw runtime;
                    if (cause instanceof Error error) throw error;
                    throw new IllegalStateException("EMI " + label + " failed", cause);
                }
            }
        } finally {
            if (interrupted) Thread.currentThread().interrupt();
        }
    }

    private static final class ClientTask<T> implements Runnable {
        private final Session session;
        private final Supplier<T> supplier;
        private final CompletableFuture<T> done = new CompletableFuture<>();
        // 0 queued, 1 running, 2 finished, 3 cancelled before execution.
        private int state;
        private ClientTask(Session session, Supplier<T> supplier) { this.session = session; this.supplier = supplier; }
        private synchronized boolean cancelQueued(Throwable failure) {
            if (state != 0) return false;
            state = 3;
            done.completeExceptionally(failure);
            return true;
        }
        @Override public void run() {
            synchronized (this) {
                if (state != 0) return;
                state = 1;
            }
            try {
                T result;
                Session previous = SESSION.get();
                SESSION.set(session);
                try {
                    check(session);
                    result = supplier.get();
                } finally {
                    if (previous == null) SESSION.remove();
                    else SESSION.set(previous);
                }
                done.complete(result);
            } catch (Throwable failure) {
                done.completeExceptionally(failure);
            } finally {
                synchronized (this) { state = 2; }
            }
        }
    }

    /** The worker can only publish completion/error for the job which still owns the generation. */
    public static void publishStatus(int status) {
        Session session = SESSION.get();
        if (session == null) {
            ReloadManagerAccess.reforging$setStatus(status);
            return;
        }
        check(session);
        synchronized (LOCK) {
            if (active != session || session.request.generation() != generation) throw new Cancelled(session);
            ReloadManagerAccess.reforging$setStatus(status);
        }
    }

    /** Builds on 1.0.9's UI-thread repair, adding a generation check inside the queued task. */
    public static void updateWidget(EmiSearchWidget widget) {
        runClientTask(Minecraft.getInstance(), () -> {
            widget.update();
            checkpoint();
            EmiScreenManager.forceRecalculate();
            return null;
        }, "client update");
    }

    private record Request(long generation, boolean clear, Runnable work, int attempt) {}
    private static final class Session {
        final Request request;
        ClientLevel level;
        IJeiRuntime runtime;
        Session(Request request) { this.request = request; }
    }

    private static final class Cancelled extends Error {
        final Session session;
        Cancelled(Session session) { super("Stale EMI reload generation", null, false, false); this.session = session; }
    }
    private static final class WaitFailure extends Error {
        WaitFailure(String message) { super(message); }
        WaitFailure(String message, Throwable cause) { super(message, cause); }
    }
}
