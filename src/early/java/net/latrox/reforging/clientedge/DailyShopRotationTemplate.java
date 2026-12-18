package net.latrox.reforging.clientedge;

import java.lang.reflect.Method;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Bytecode template whose static methods are injected verbatim into
 * {@code dev.tysontheember.embersquesting.client.ui.ShopView} and
 * {@code dev.tysontheember.embersquesting.server.ShopEngine} by
 * {@link DailyShopRotationProvider}.
 *
 * <p>Rotates the {@code shop_daily} chapter's 24-entry pool deterministically each UTC day
 * so 6 fresh balanced offers appear daily (1 from each 4-item category block), while keeping
 * original entry indices intact for native cooldowns and server-side purchase validation.
 * Uses zero {@code invokedynamic} sites, zero self calls, and zero direct Embers Questing
 * compile references.
 */
final class DailyShopRotationTemplate {
    private DailyShopRotationTemplate() {}

    static List<?> filterDailyRows(Object chapter, List<?> rows) {
        if (chapter == null || rows == null || rows.size() <= 6) {
            return rows;
        }
        try {
            Method idMethod = chapter.getClass().getMethod("id");
            Object id = idMethod.invoke(chapter);
            if (!"shop_daily".equals(id)) {
                return rows;
            }
            // Keep full pool visible when quest editor mode is active
            try {
                ClassLoader cl = chapter.getClass().getClassLoader();
                Class<?> editor = Class.forName(
                        "dev.tysontheember.embersquesting.client.editor.ClientEditor", false, cl);
                Method active = editor.getMethod("active");
                if (Boolean.TRUE.equals(active.invoke(null))) {
                    return rows;
                }
            } catch (Throwable ignored) {
            }

            int poolSize = rows.size();
            try {
                Method shopMethod = chapter.getClass().getMethod("shop");
                Object optShop = shopMethod.invoke(chapter);
                if (optShop instanceof Optional) {
                    Object shopObj = ((Optional<?>) optShop).orElse(null);
                    if (shopObj != null) {
                        Object entries = shopObj.getClass().getMethod("entries").invoke(shopObj);
                        if (entries instanceof List) {
                            poolSize = ((List<?>) entries).size();
                        }
                    }
                }
            } catch (Throwable ignored) {
            }
            if (poolSize <= 6) {
                return rows;
            }

            long day = LocalDate.now(ZoneOffset.UTC).toEpochDay();
            boolean[] active = new boolean[poolSize];
            if (poolSize == 24) {
                for (int g = 0; g < 6; g++) {
                    int offset = (int) Math.floorMod(day * 3L + (long) g * 7L + (day / 4L) * (long) (g + 1), 4L);
                    active[g * 4 + offset] = true;
                }
            } else {
                int[] perm = new int[poolSize];
                for (int i = 0; i < poolSize; i++) {
                    perm[i] = i;
                }
                long state = day * 6364136223846793005L + 1442695040888963407L;
                for (int i = poolSize - 1; i > 0; i--) {
                    state = state * 6364136223846793005L + 1442695040888963407L;
                    int j = (int) Math.floorMod(state >>> 16, (long) (i + 1));
                    int tmp = perm[i];
                    perm[i] = perm[j];
                    perm[j] = tmp;
                }
                for (int k = 0; k < 6; k++) {
                    active[perm[k]] = true;
                }
            }

            List<Object> filtered = new ArrayList<Object>(6);
            Method indexMethod = null;
            for (int i = 0; i < rows.size(); i++) {
                Object row = rows.get(i);
                if (row == null) {
                    continue;
                }
                if (indexMethod == null) {
                    indexMethod = row.getClass().getDeclaredMethod("index");
                    indexMethod.setAccessible(true);
                }
                int idx = ((Integer) indexMethod.invoke(row)).intValue();
                if (idx >= 0 && idx < poolSize && active[idx]) {
                    filtered.add(row);
                }
            }
            return filtered.isEmpty() ? rows : filtered;
        } catch (Throwable ignored) {
            return rows;
        }
    }

    static boolean isDailyPurchaseAllowed(Object payload) {
        if (payload == null) {
            return true;
        }
        try {
            Method chMethod = payload.getClass().getMethod("chapter");
            Object chId = chMethod.invoke(payload);
            if (!"shop_daily".equals(chId)) {
                return true;
            }
            int idx = ((Integer) payload.getClass().getMethod("entry").invoke(payload)).intValue();
            ClassLoader cl = payload.getClass().getClassLoader();
            Class<?> sq = Class.forName(
                    "dev.tysontheember.embersquesting.server.ServerQuests", false, cl);
            Object book = sq.getMethod("book").invoke(null);
            if (book == null) {
                return true;
            }
            Object chapters = book.getClass().getMethod("chapters").invoke(book);
            if (!(chapters instanceof Map)) {
                return true;
            }
            Object chapter = ((Map<?, ?>) chapters).get("shop_daily");
            if (chapter == null) {
                return true;
            }
            Object optShop = chapter.getClass().getMethod("shop").invoke(chapter);
            if (!(optShop instanceof Optional)) {
                return true;
            }
            Object shopObj = ((Optional<?>) optShop).orElse(null);
            if (shopObj == null) {
                return true;
            }
            Object entries = shopObj.getClass().getMethod("entries").invoke(shopObj);
            if (!(entries instanceof List)) {
                return true;
            }
            int poolSize = ((List<?>) entries).size();
            if (poolSize <= 6) {
                return true;
            }
            if (idx < 0 || idx >= poolSize) {
                return false;
            }

            long day = LocalDate.now(ZoneOffset.UTC).toEpochDay();
            if (poolSize == 24) {
                int g = idx / 4;
                int offset = (int) Math.floorMod(day * 3L + (long) g * 7L + (day / 4L) * (long) (g + 1), 4L);
                return idx == g * 4 + offset;
            }
            int[] perm = new int[poolSize];
            for (int i = 0; i < poolSize; i++) {
                perm[i] = i;
            }
            long state = day * 6364136223846793005L + 1442695040888963407L;
            for (int i = poolSize - 1; i > 0; i--) {
                state = state * 6364136223846793005L + 1442695040888963407L;
                int j = (int) Math.floorMod(state >>> 16, (long) (i + 1));
                int tmp = perm[i];
                perm[i] = perm[j];
                perm[j] = tmp;
            }
            for (int k = 0; k < 6; k++) {
                if (perm[k] == idx) {
                    return true;
                }
            }
            return false;
        } catch (Throwable ignored) {
            return true;
        }
    }
}
