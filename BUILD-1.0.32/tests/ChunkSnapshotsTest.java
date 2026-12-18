package net.latrox.reforging.snapshots;

import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;
import net.conczin.immersive_optimization.CommonClass;
import net.conczin.immersive_optimization.NeoForgeForcedChunkLookup;

public final class ChunkSnapshotsTest {
    public static void main(String[] args) throws Exception {
        var provider = new NeoForgeForcedChunkLookup();
        CommonClass.forcedChunkLookup = provider;
        ChunkSnapshots.Bridge.install();
        var wrapped = CommonClass.forcedChunkLookup;
        check(wrapped != provider);
        ChunkSnapshots.Bridge.install();
        check(CommonClass.forcedChunkLookup == wrapped);
        CommonClass.ForcedChunkLookup custom = level -> LongSet.of(1);
        CommonClass.forcedChunkLookup = custom;
        ChunkSnapshots.Bridge.install();
        check(CommonClass.forcedChunkLookup == custom);

        var clock = new AtomicLong();
        var snapshot = new TicketSnapshot<Integer>(clock::get);
        var queue = new LinkedBlockingQueue<Runnable>();
        var main = Thread.currentThread();
        var live = new AtomicBoolean(true);
        var count = new AtomicInteger();
        Supplier<Map<Integer, LongSet>> tickets = () -> {
            check(Thread.currentThread() == main);
            var result = new HashMap<Integer, LongSet>();
            int iteration = count.incrementAndGet();
            for (int i = 0; i < 19; i++) result.put(i, LongSet.of(iteration, 9000000000L + i));
            return result;
        };
        Supplier<Map<Integer, LongSet>> read = () -> snapshot.read(main, queue::add, live::get, tickets);
        check(read.get().get(0).equals(LongSet.of(1, 9000000000L)) && queue.isEmpty());
        try (var worker = java.util.concurrent.Executors.newSingleThreadExecutor()) {
            clock.addAndGet(500_000_000L);
            var next = worker.submit(read::get);
            queue.poll(3, TimeUnit.SECONDS).run();
            check(next.get().get(0).equals(LongSet.of(2, 9000000000L)));
            for (int i = 1; i < 19; i++) {
                check(worker.submit(read::get).get().get(i).equals(LongSet.of(2, 9000000000L + i)));
            }
            check(queue.isEmpty() && count.get() == 2);
            clock.addAndGet(500_000_000L);
            // A paused server keeps the last set and never accumulates a task backlog.
            check(worker.submit(read::get).get(3, TimeUnit.SECONDS).get(0).contains(2));
            check(worker.submit(read::get).get(3, TimeUnit.SECONDS).get(0).contains(2));
            check(queue.size() == 1 && count.get() == 2);
            queue.remove().run();
            check(count.get() == 3);
            clock.addAndGet(500_000_000L);
            var stopping = worker.submit(read::get);
            var queued = queue.poll(3, TimeUnit.SECONDS);
            live.set(false);
            queued.run();
            check(stopping.get().get(0).contains(3) && worker.submit(read::get).get().get(0).contains(3));
            check(queue.isEmpty() && count.get() == 3);
            live.set(true);
            check(worker.submit(() -> snapshot.read(main, Runnable::run, live::get, tickets)).get().get(0).contains(3));
            check(count.get() == 3);
        }
        System.out.println("Verified optional provider, ownership, 19 dimensions, pause, recovery, shutdown and queue limits");
    }

    private static void check(boolean valid) {
        if (!valid) throw new AssertionError();
    }
}
