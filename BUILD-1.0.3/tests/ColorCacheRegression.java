import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import net.latrox.reforging.reload.client.ModelGenerationColorCache;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;

public final class ColorCacheRegression {
    static int passed;
    static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
        passed++;
    }
    public static void main(String[] args) {
        var helper = new ModelGenerationColorCache();
        var colors = new Object2IntOpenHashMap<String>();
        Object oldModels = new Object(), newModels = new Object();
        colors.put("stale", 77);
        check(helper.get(oldModels, "stone", colors, () -> OptionalInt.of(0xFF123456)) == 0xFF123456
                && !colors.containsKey("stale"), "Initial model generation must discard stale original cache");
        check(helper.get(oldModels, "stone", colors, () -> { throw new AssertionError("closed old image was sampled"); })
                == 0xFF123456, "Known colors remain usable during atlas/model handoff");
        check(helper.get(oldModels, "new leaf", colors, OptionalInt::empty) == 0xFFFFFFFF
                && !colors.containsKey("new leaf"), "Missing transition sprite must not poison the cache");
        check(helper.get(oldModels, "new leaf", colors, () -> OptionalInt.of(0xFF00AA00)) == 0xFF00AA00,
                "A formerly unavailable live sprite must be retried");
        check(helper.get(newModels, "stone", colors, () -> OptionalInt.of(0xFF998877)) == 0xFF998877
                && !colors.containsKey("new leaf"), "New baked model generation invalidates every previous color");
        try { helper.get(newModels, "broken", colors, () -> { throw new IllegalArgumentException("real failure"); });
            throw new AssertionError("Unexpected exception suppression");
        } catch (IllegalArgumentException expected) { check(!colors.containsKey("broken"), "Real failures propagate uncached"); }
        var calls = new AtomicInteger();
        int color = ModelGenerationColorCache.averageArgb(2, 2, (x,y) -> {
            calls.incrementAndGet();
            return new int[]{0xFFFF0000,0xFF0000FF,0x0000FF00,0x80FF0000}[y*2+x];
        });
        check(color == 0xFFAA0055 && calls.get() == 4, "ARGB channels, transparent pixels and one read per pixel");
        check(ModelGenerationColorCache.averageArgb(1,1,(x,y)->0) == 0xFFFFFFFF,
                "Completely transparent sprites must produce a stable neutral tint");
        check(ModelGenerationColorCache.averageArgb(1,1,(x,y)->0xFFFF0000) == 0xFFFF0000,
                "Native ARGB red must not become ABGR blue");
        check(helper.get(null,"startup",colors,()->{throw new AssertionError();})==0xFFFFFFFF
                && !colors.containsKey("startup"), "Null-generation helper fallback is transient");
        System.out.println("PASS " + passed + " color/reload regression checks");
    }
}
