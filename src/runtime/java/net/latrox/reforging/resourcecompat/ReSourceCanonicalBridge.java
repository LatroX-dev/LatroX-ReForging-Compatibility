package net.latrox.reforging.resourcecompat;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.ModList;
import org.slf4j.LoggerFactory;

/**
 * Optional zero-dependency bridge to {@code dev.latrox.resourceunified.api.ReSourceApi#resolveCanonical(ItemStack)}.
 * Inactive whenever {@code resourceunified} is not loaded.
 */
public final class ReSourceCanonicalBridge {
    private static final String API_CLASS = "dev.latrox.resourceunified.api.ReSourceApi";
    private static final String METHOD_NAME = "resolveCanonical";

    private static final class Holder {
        private static final MethodHandle RESOLVE = bind(ReSourceCanonicalBridge.class.getClassLoader());
    }

    private ReSourceCanonicalBridge() {}

    public static boolean isActive() {
        var modList = ModList.get();
        return modList != null && modList.isLoaded("resourceunified") && Holder.RESOLVE != null;
    }

    public static ItemStack canonicalDrop(ItemStack original) {
        if (original == null || original.isEmpty() || !isActive()) return original;
        try {
            ItemStack converted = (ItemStack) Holder.RESOLVE.invokeExact(original);
            return converted != null ? converted : original;
        } catch (Throwable error) {
            LoggerFactory.getLogger("ReForging/ResourceCompat").warn(
                    "Unable to resolve canonical drop via ReSourceApi; keeping original stack", error);
            return original;
        }
    }

    /** Exposed for isolated verification against a real ReSource Unified JAR without booting FML. */
    public static MethodHandle bind(ClassLoader loader) {
        try {
            Class<?> api = Class.forName(API_CLASS, false, loader);
            return MethodHandles.publicLookup().findStatic(
                    api, METHOD_NAME, MethodType.methodType(ItemStack.class, ItemStack.class));
        } catch (ReflectiveOperationException | LinkageError unavailable) {
            return null;
        }
    }
}
