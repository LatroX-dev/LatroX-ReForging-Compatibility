package net.latrox.reforging.optional;

import java.util.LinkedHashMap;
import java.util.Map;

/** Resolve optional inputs without mutating a shared registry or initializing an optional provider. */
public final class OptionalSources {
    public static final String POSSESSED_BEE = "occultism:possessed_bee";

    private OptionalSources() {}

    public static boolean providerPresent(ClassLoader loader) {
        try {
            Class.forName("net.luckperms.api.LuckPermsProvider", false, loader);
            return true;
        } catch (ClassNotFoundException absent) {
            return false;
        }
    }

    /** The complete ingredient set remains available for flowering and other uses. */
    public static <T> Map<String, T> incubatable(Map<String, T> bees, String type, boolean hasEgg) {
        if (hasEgg || !POSSESSED_BEE.equals(type) || !bees.containsKey(POSSESSED_BEE)) return bees;
        Map<String, T> result = new LinkedHashMap<>(bees);
        result.remove(POSSESSED_BEE);
        return result;
    }
}
