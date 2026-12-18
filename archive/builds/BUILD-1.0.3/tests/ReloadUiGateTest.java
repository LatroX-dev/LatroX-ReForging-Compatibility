import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import net.latrox.reforging.emisearch.ReloadUiGate;

public final class ReloadUiGateTest {
    static int checks;
    static void check(boolean value) { checks++; if (!value) throw new AssertionError("check " + checks); }
    static void await(CountDownLatch latch) {
        try { if (!latch.await(2, TimeUnit.SECONDS)) throw new AssertionError("test latch timeout"); }
        catch (InterruptedException e) { throw new AssertionError(e); }
    }
    static Thread worker(Runnable run) { Thread t = new Thread(run,"test-worker"); t.start(); return t; }
    public static void main(String[] args) throws Exception {
        AtomicInteger count = new AtomicInteger();
        ReloadUiGate.run(count::incrementAndGet, () -> true, r -> { throw new AssertionError("scheduling on client"); }, 1000);
        check(count.get() == 1);
        try (ExecutorService client = Executors.newSingleThreadExecutor(r -> new Thread(r, "test-client"))) {
            AtomicReference<String> thread = new AtomicReference<>();
            List<String> order = new CopyOnWriteArrayList<>();
            order.add("baked");
            ReloadUiGate.run(() -> { thread.set(Thread.currentThread().getName()); order.add("updated"); }, () -> false, client,1000);
            order.add("finished");
            check(thread.get().equals("test-client"));
            check(order.equals(List.of("baked","updated","finished")));
            RuntimeException nativeFailure = new IllegalArgumentException("native UI failure");
            try { ReloadUiGate.run(() -> { throw nativeFailure; }, () -> false, client,1000); throw new AssertionError(); }
            catch (RuntimeException got) { check(got == nativeFailure); }
            Error nativeFatal = new AssertionError("native UI fatal");
            try { ReloadUiGate.run(() -> { throw nativeFatal; }, () -> false, client,1000); throw new AssertionError(); }
            catch (Error got) { check(got == nativeFatal); }
        }
        AtomicReference<Runnable> queue = new AtomicReference<>();
        try { ReloadUiGate.run(count::incrementAndGet, () -> false, queue::set,5); throw new AssertionError(); }
        catch (IllegalStateException ex) { check(ex.getCause() instanceof TimeoutException); }
        queue.get().run(); queue.get().run(); check(count.get() == 1);
        Thread.currentThread().interrupt();
        try { ReloadUiGate.run(count::incrementAndGet, () -> false, r -> { throw new AssertionError("must not enqueue"); },1000); throw new AssertionError(); }
        catch (IllegalStateException ex) { check(ex.getCause() instanceof InterruptedException); check(Thread.currentThread().isInterrupted()); }
        finally { Thread.interrupted(); }
        RejectedExecutionException rejected = new RejectedExecutionException("client closing");
        try { ReloadUiGate.run(count::incrementAndGet, () -> false, r -> { throw rejected; },1000); throw new AssertionError(); }
        catch (RejectedExecutionException ex) { check(ex == rejected); }

        // A cancelled queued action cannot run after a retry; current input is read on the client.
        CountDownLatch enqueued = new CountDownLatch(1);
        AtomicReference<Throwable> outcome = new AtomicReference<>();
        Thread waiting = worker(() -> {
            try { ReloadUiGate.run(count::incrementAndGet, () -> false, r -> { queue.set(r); enqueued.countDown(); },1000); }
            catch(Throwable ex) { outcome.set(ex); check(Thread.currentThread().isInterrupted()); }
        });
        await(enqueued); waiting.interrupt(); waiting.join(2000);
        check(!waiting.isAlive()); check(outcome.get().getCause() instanceof InterruptedException);
        queue.get().run(); check(count.get() == 1);

        for (boolean interrupt : new boolean[]{false,true}) {
            CountDownLatch started = new CountDownLatch(1), release = new CountDownLatch(1);
            AtomicBoolean finished = new AtomicBoolean(), returned = new AtomicBoolean();
            AtomicReference<Throwable> error = new AtomicReference<>();
            try (ExecutorService client = Executors.newSingleThreadExecutor()) {
                Thread active = worker(() -> {
                    try {
                        ReloadUiGate.run(() -> { started.countDown(); await(release); finished.set(true); }, () -> false, client,20);
                    } catch (Throwable ex) { error.set(ex); check(Thread.currentThread().isInterrupted()); }
                    returned.set(true);
                });
                await(started);
                if (interrupt) active.interrupt();
                Thread.sleep(50); check(!returned.get()); check(!finished.get());
                release.countDown(); active.join(2000);
                check(!active.isAlive()); check(finished.get()); check(returned.get());
                check(interrupt ? error.get().getCause() instanceof InterruptedException : error.get() == null);
            }
        }
        AtomicReference<String> text = new AtomicReference<>("old"), observed = new AtomicReference<>();
        CountDownLatch posted = new CountDownLatch(1);
        Thread textWorker = worker(() -> ReloadUiGate.run(() -> observed.set(text.get()), () -> false,
                r -> { queue.set(r); posted.countDown(); },1000));
        await(posted); text.set("@refinedstorage grid"); queue.get().run(); queue.get().run(); textWorker.join(2000);
        check(!textWorker.isAlive()); check(observed.get().equals("@refinedstorage grid"));
        check(text.get().equals("@refinedstorage grid"));
        // Sequential completions are not coalesced or lost.
        try (ExecutorService client = Executors.newSingleThreadExecutor()) {
            for (int i=0;i<100;i++) ReloadUiGate.run(count::incrementAndGet, () -> false,client,1000);
        }
        check(count.get() == 101);
        System.out.println("PASS " + checks + " checks: client affinity/order, current text, exactly once, 100 updates, native failures, queued cancellation, running-action timeout/interruption, shutdown rejection");
    }
}
