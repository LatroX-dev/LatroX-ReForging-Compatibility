package net.latrox.reforging.clientedge;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * Bytecode template copied into {@code dev.emi.emi.registry.EmiStackList} by
 * {@link EmiModSortProvider}. Zero direct EMI references, zero inner classes, zero lambdas.
 *
 * <p>When {@code EmiConfig.indexSource == IndexSource.REGISTERED}, orders namespace
 * {@code IndexGroup}s with {@code minecraft} first and every other mod alphabetically A-Z
 * by display mod name (falling back to namespace). Leaves {@code CREATIVE} and
 * {@code CREATIVE_PLUS_REGISTERED} untouched.
 */
final class EmiModSortTemplate {
    private EmiModSortTemplate() {}

    @SuppressWarnings("unchecked")
    static Collection<Object> orderNamespaceGroups(Map<?, ?> namespaceGroups) {
        if (namespaceGroups == null || namespaceGroups.size() <= 1) {
            return namespaceGroups == null
                    ? Collections.emptyList()
                    : (Collection<Object>) namespaceGroups.values();
        }
        try {
            Class<?> cfg = Class.forName("dev.emi.emi.config.EmiConfig");
            Field f = cfg.getField("indexSource");
            Object src = f.get(null);
            if (src == null || !"REGISTERED".equals(String.valueOf(src))) {
                return (Collection<Object>) namespaceGroups.values();
            }
        } catch (Throwable ignored) {
            return (Collection<Object>) namespaceGroups.values();
        }

        Method getModName = null;
        try {
            Class<?> emiUtil = Class.forName("dev.emi.emi.EmiUtil");
            getModName = emiUtil.getMethod("getModName", String.class);
        } catch (Throwable ignored) {
        }

        TreeMap<String, Object> sorted = new TreeMap<>();
        for (Map.Entry<?, ?> e : namespaceGroups.entrySet()) {
            String ns = e.getKey() == null ? "" : String.valueOf(e.getKey());
            String display = ns;
            if (getModName != null && !ns.isEmpty()) {
                try {
                    Object res = getModName.invoke(null, ns);
                    if (res instanceof String s && !s.isEmpty()) {
                        display = s;
                    }
                } catch (Throwable ignored) {
                }
            }
            String key;
            if ("minecraft".equals(ns)) {
                key = "0\u0000minecraft";
            } else {
                StringBuilder sb = new StringBuilder(32);
                sb.append("1\u0000");
                sb.append(display.toLowerCase(Locale.ROOT));
                sb.append('\u0000');
                sb.append(ns.toLowerCase(Locale.ROOT));
                key = sb.toString();
            }
            sorted.put(key, e.getValue());
        }
        List<Object> ordered = new ArrayList<>(sorted.size());
        ordered.addAll(sorted.values());
        return ordered;
    }
}
