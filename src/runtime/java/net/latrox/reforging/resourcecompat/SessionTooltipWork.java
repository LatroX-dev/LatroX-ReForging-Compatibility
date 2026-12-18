package net.latrox.reforging.resourcecompat;

import java.util.concurrent.CancellationException;
import java.util.function.Supplier;
import net.minecraft.client.searchtree.SearchTree;

/** A search session's lifetime, without a reference to its connection, level or search trees. */
public final class SessionTooltipWork {
    public interface Owner {
        void reforging$closeTooltipSearch();
    }

    private static final ScopedValue<SessionTooltipWork> CURRENT = ScopedValue.newInstance();
    private volatile boolean closed;

    public void close() {
        closed = true;
    }

    // NeoForge's creative search submitter is static. Carry the owner through each reload.
    public Runnable bind(Runnable submit) {
        return () -> {
            if (!closed) ScopedValue.where(CURRENT, this).run(submit);
        };
    }

    public static Supplier<SearchTree<?>> worker(Supplier<SearchTree<?>> build) {
        if (!CURRENT.isBound()) return build;
        var session = CURRENT.get();
        return () -> ScopedValue.where(CURRENT, session).call(() -> {
            if (session.closed) return SearchTree.empty();
            try {
                var result = build.get();
                return session.closed ? SearchTree.empty() : result;
            } catch (SearchClosed stopped) {
                return SearchTree.empty();
            }
        });
    }

    public static void beforeTooltip() {
        if (CURRENT.isBound() && CURRENT.get().closed) throw new SearchClosed();
    }

    private static final class SearchClosed extends CancellationException {
        private static final long serialVersionUID = 1L;
    }
}
