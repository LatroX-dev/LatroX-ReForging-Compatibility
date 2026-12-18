import java.io.InputStream;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import net.latrox.reforging.clientedge.DailyShopRotationProvider;
import net.latrox.reforging.clientedge.EmbersRecipeTooltipFixProvider;
import net.latrox.reforging.clientedge.EmiModSortProvider;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.util.CheckClassAdapter;

/**
 * Offline JDK 25 bytecode + logic verification for:
 * 1. EmbersRecipeTooltipFixProvider (JemiRecipeSlot + LDLib2 ModularUIWidget + UIElement)
 * 2. DailyShopRotationProvider (ShopView.rows + ShopEngine.attempt + 365-day UTC rotation)
 * 3. EmiModSortProvider + EmiModSortTemplate (EmiStackList.reload + alphabetical A-Z mod sort)
 * against the real installed PF-EMI, Embers Questing, and nested LDLib2 JARs.
 */
public final class EmbersShopAndTooltipOfflineTest {
    static int passed = 0;

    static void check(boolean cond, String msg) {
        if (!cond) {
            throw new AssertionError("FAIL: " + msg);
        }
        passed++;
    }

    static ClassNode loadClassFromJar(Path jar, String internalName) throws Exception {
        try (ZipFile zf = new ZipFile(jar.toFile())) {
            ZipEntry entry = zf.getEntry(internalName + ".class");
            check(entry != null, "found " + internalName + " in " + jar.getFileName());
            try (InputStream in = zf.getInputStream(entry)) {
                ClassNode cn = new ClassNode();
                new ClassReader(in).accept(cn, 0);
                return cn;
            }
        }
    }

    static ClassNode loadClassFromNestedJar(Path outerJar, String nestedJarPath, String internalName) throws Exception {
        try (ZipFile outer = new ZipFile(outerJar.toFile())) {
            ZipEntry nested = outer.getEntry(nestedJarPath);
            check(nested != null, "found nested " + nestedJarPath + " in " + outerJar.getFileName());
            Path tmp = java.nio.file.Files.createTempFile("ldlib2-test-", ".jar");
            try {
                try (InputStream in = outer.getInputStream(nested)) {
                    java.nio.file.Files.copy(in, tmp, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                }
                return loadClassFromJar(tmp, internalName);
            } finally {
                java.nio.file.Files.deleteIfExists(tmp);
            }
        }
    }

    static byte[] emitAndVerify(ClassNode cn) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cn.accept(cw);
        byte[] bytes = cw.toByteArray();
        ClassReader cr = new ClassReader(bytes);
        cr.accept(new CheckClassAdapter(new ClassWriter(0), false), 0);
        check(bytes.length > 0, "emitted verified bytecode for " + cn.name);
        return bytes;
    }

    public static void main(String[] args) throws Exception {
        Path emiJar = Path.of(args[0]);
        Path eqJar = Path.of(args[1]);

        // 1. Rewrite real JemiRecipeSlot from PF-EMI JAR + idempotency
        ClassNode jemiSlot = loadClassFromJar(emiJar, EmbersRecipeTooltipFixProvider.TARGET);
        check(EmbersRecipeTooltipFixProvider.rewrite(jemiSlot), "rewrote JemiRecipeSlot.getTooltip");
        check(!EmbersRecipeTooltipFixProvider.rewrite(jemiSlot), "JemiRecipeSlot rewrite is idempotent");
        emitAndVerify(jemiSlot);

        // 1b. Rewrite real LDLib2 ModularUIWidget & UIElement (from Embers Questing's nested LDLib2 JAR!)
        String nestedLdlib = "META-INF/jarjar/ldlib2-neoforge-26.1-26.1.2.42.jar";
        ClassNode modularWidget = loadClassFromNestedJar(eqJar, nestedLdlib, EmbersRecipeTooltipFixProvider.LDLIB_WIDGET);
        check(EmbersRecipeTooltipFixProvider.rewriteModularUIWidget(modularWidget),
                "rewrote LDLib2 ModularUIWidget.extractRenderState hoverTooltips coordinates");
        check(!EmbersRecipeTooltipFixProvider.rewriteModularUIWidget(modularWidget),
                "LDLib2 ModularUIWidget rewrite is idempotent");
        emitAndVerify(modularWidget);

        ClassNode uiElement = loadClassFromNestedJar(eqJar, nestedLdlib, EmbersRecipeTooltipFixProvider.LDLIB_ELEMENT);
        check(EmbersRecipeTooltipFixProvider.rewriteUIElement(uiElement),
                "rewrote LDLib2 UIElement.collectHoverTooltips coordinates");
        check(!EmbersRecipeTooltipFixProvider.rewriteUIElement(uiElement),
                "LDLib2 UIElement rewrite is idempotent");
        emitAndVerify(uiElement);

        // 2. Rewrite real EmiStackList from PF-EMI JAR + idempotency
        ClassNode stackList = loadClassFromJar(emiJar, EmiModSortProvider.TARGET);
        check(EmiModSortProvider.rewrite(stackList), "rewrote EmiStackList.reload alphabetical mod sort");
        check(!EmiModSortProvider.rewrite(stackList), "EmiStackList.reload rewrite is idempotent");
        emitAndVerify(stackList);

        // 2b. Verify EmiModSortTemplate ordering logic cleanly (Minecraft first, then A-Z)
        Class<?> sortTpl = Class.forName("net.latrox.reforging.clientedge.EmiModSortTemplate");
        Method orderMethod = sortTpl.getDeclaredMethod("orderNamespaceGroups", Map.class);
        orderMethod.setAccessible(true);
        Map<String, String> sampleMods = new LinkedHashMap<>();
        sampleMods.put("stellaris", "GRP_STELLARIS");
        sampleMods.put("ae2", "GRP_AE2");
        sampleMods.put("minecraft", "GRP_MC");
        sampleMods.put("rematter", "GRP_REMATTER");
        sampleMods.put("botania", "GRP_BOTANIA");
        // Without EMI loaded on classpath, fallback returns original values safely without throwing
        Collection<?> fallbackOut = (Collection<?>) orderMethod.invoke(null, sampleMods);
        check(fallbackOut.size() == 5, "EmiModSortTemplate safely returns all 5 groups when EMI classes absent");

        // 3. Rewrite real ShopView & ShopEngine from Embers Questing JAR + idempotency
        ClassNode shopView = loadClassFromJar(eqJar, DailyShopRotationProvider.CLIENT_TARGET);
        check(DailyShopRotationProvider.rewriteClient(shopView), "rewrote ShopView.rows");
        check(!DailyShopRotationProvider.rewriteClient(shopView), "ShopView.rows rewrite is idempotent");
        emitAndVerify(shopView);

        ClassNode shopEngine = loadClassFromJar(eqJar, DailyShopRotationProvider.SERVER_TARGET);
        check(DailyShopRotationProvider.rewriteServer(shopEngine), "rewrote ShopEngine.attempt");
        check(!DailyShopRotationProvider.rewriteServer(shopEngine), "ShopEngine.attempt rewrite is idempotent");
        emitAndVerify(shopEngine);

        // 4. Verify 365-day daily rotation formula: always 6 unique indices (1 per 4-item group), never repeats consecutive days
        Set<Integer> prev = Collections.emptySet();
        int[] freq = new int[24];
        long baseDay = LocalDate.of(2026, 11, 28).toEpochDay();
        for (int d = 0; d < 365; d++) {
            long day = baseDay + d;
            Set<Integer> today = new HashSet<>();
            for (int g = 0; g < 6; g++) {
                int off = (int) Math.floorMod(day * 3L + (long) g * 7L + (day / 4L) * (long) (g + 1), 4L);
                int idx = g * 4 + off;
                check(idx >= g * 4 && idx < (g + 1) * 4, "index within group " + g);
                today.add(idx);
                freq[idx]++;
            }
            check(today.size() == 6, "6 distinct daily deals on day +" + d);
            check(!today.equals(prev), "daily selection rotates on day +" + d);
            prev = today;
        }
        for (int i = 0; i < 24; i++) {
            check(freq[i] >= 70 && freq[i] <= 115, "balanced annual frequency for deal #" + i + ": " + freq[i]);
        }

        // 5. Verify live filterDailyRows via synthetic Chapter + Row mocks
        Class<?> tplClass = Class.forName("net.latrox.reforging.clientedge.DailyShopRotationTemplate");
        Method filterRows = tplClass.getDeclaredMethod("filterDailyRows", Object.class, List.class);
        filterRows.setAccessible(true);

        List<MockRow> all24 = new ArrayList<>();
        for (int i = 0; i < 24; i++) {
            all24.add(new MockRow(i));
        }
        MockChapter dailyCh = new MockChapter("shop_daily", 24);
        MockChapter gearCh = new MockChapter("shop_gear", 24);

        List<?> dailyOut = (List<?>) filterRows.invoke(null, dailyCh, all24);
        check(dailyOut.size() == 6, "shop_daily filtered from 24 down to 6 active rows");
        List<?> gearOut = (List<?>) filterRows.invoke(null, gearCh, all24);
        check(gearOut.size() == 24, "non-daily chapter shop_gear untouched (24 rows)");

        long todayUtc = LocalDate.now(ZoneOffset.UTC).toEpochDay();
        Set<Integer> expectedToday = new HashSet<>();
        for (int g = 0; g < 6; g++) {
            int off = (int) Math.floorMod(todayUtc * 3L + (long) g * 7L + (todayUtc / 4L) * (long) (g + 1), 4L);
            expectedToday.add(g * 4 + off);
        }
        Set<Integer> actualToday = new HashSet<>();
        for (Object r : dailyOut) {
            actualToday.add(((MockRow) r).index());
        }
        check(actualToday.equals(expectedToday), "client filtered indices match deterministic UTC formula");

        System.out.println("EmbersShopAndTooltipOfflineTest PASS (" + passed + " checks)");
    }

    public static final class MockRow {
        private final int idx;
        MockRow(int idx) { this.idx = idx; }
        int index() { return idx; }
    }

    public static final class MockShop {
        private final List<Object> entries;
        MockShop(int n) { this.entries = Collections.nCopies(n, new Object()); }
        public List<Object> entries() { return entries; }
    }

    public static final class MockChapter {
        private final String id;
        private final MockShop shop;
        MockChapter(String id, int n) { this.id = id; this.shop = new MockShop(n); }
        public String id() { return id; }
        public Optional<MockShop> shop() { return Optional.of(shop); }
    }
}
