package net.latrox.reforging.catalogreload;

import java.util.IdentityHashMap;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import dev.emi.emi.jemi.JemiPlugin;
import net.latrox.reforging.emilifecycle.EmiLifecycleCoordinator;
import mezz.jei.api.recipe.IRecipeLookup;
import mezz.jei.api.recipe.IRecipeManager;
import mezz.jei.api.recipe.types.IRecipeType;
import mezz.jei.api.runtime.IJeiRuntime;

/** Client-only call sites; retains native recipe objects and JEI's visibility semantics. */
public final class CatalogReloadCompat {
    private static final Set<String> CURRENT_CATEGORIES = Set.of("stellaris:blending",
            "stellaris:electrolyze", "stellaris:fuel_refinery", "stellaris:rocket_station",
            "easy_mob_farm:mob_farm");
    private static final Map<IRecipeType<?>, List<?>> published = new IdentityHashMap<>();
    private static final Map<IRecipeType<?>, Set<Object>> retired = new IdentityHashMap<>();
    private static IRecipeManager activeManager;
    private static boolean changed;
    private static List<?> currentFarm;
    private static IRecipeManager farmManager;
    private static final Set<Object> retiredFarm = identitySet();
    private static final ThreadLocal<LookupScope> lookupScope = new ThreadLocal<>();
    private record LookupScope(IRecipeType<?> type, Set<Object> obsolete) {}

    private CatalogReloadCompat() {}

    public static synchronized void clearRuntime() {
        activeManager = null;
        published.clear();
        retired.clear();
        changed = false;
    }

    /** Replaces only the four native synchronized Stellaris machine caches. */
    public static synchronized <T> void replaceRecipes(IRecipeManager manager,
            IRecipeType<T> type, List<T> recipes) {
        String id = type.getUid().toString();
        if (!id.startsWith("stellaris:") || !CURRENT_CATEGORIES.contains(id))
            throw new IllegalArgumentException("Unexpected synchronized Stellaris category: " + id);
        if (manager != activeManager) {
            activeManager = manager;
            published.clear();
            retired.clear();
        }
        @SuppressWarnings("unchecked")
        List<T> previous = (List<T>) published.get(type);
        if (sameObjects(previous, recipes)) return;
        List<T> current = List.copyOf(recipes);
        if (previous != null && !previous.isEmpty()) manager.hideRecipes(type, previous);
        manager.addRecipes(type, current);
        // A recipe object may legitimately return after an intervening cache update.
        // JEI delegates to Set.removeAll: the supplied collection must also use identity,
        // otherwise value-equal obsolete records can be unhidden through List.contains.
        Set<T> currentIdentities = Collections.newSetFromMap(new IdentityHashMap<>());
        currentIdentities.addAll(current);
        manager.unhideRecipes(type, currentIdentities);
        retire(previous, current, retired.computeIfAbsent(type, ignored -> identitySet()));
        published.put(type, current);
        changed = true;
    }

    /** The native packet may arrive after JEMI has already collected this category. */
    public static synchronized void finishRefresh() {
        if (!changed) return;
        changed = false;
        IJeiRuntime runtime = JemiPlugin.runtime;
        // If Stellaris is notified before JEMI, JEMI's own available callback starts the rebuild.
        if (runtime != null && runtime.getRecipeManager() == activeManager)
            EmiLifecycleCoordinator.runtimeAvailable();
    }

    private static boolean sameObjects(List<?> previous, List<?> current) {
        if (previous == null || previous.size() != current.size()) return false;
        for (int i = 0; i < previous.size(); i++)
            if (previous.get(i) != current.get(i)) return false;
        return true;
    }

    private static Set<Object> identitySet() {
        return Collections.newSetFromMap(new IdentityHashMap<>());
    }

    private static void retire(List<?> previous, List<?> current, Set<Object> obsolete) {
        if (previous != null) obsolete.addAll(previous);
        // Do not use Collection.removeAll: a caller list may compare by value rather than identity.
        for (Object recipe : current) obsolete.remove(recipe);
    }

    /** Records the native plugin's exact registered list; never creates or changes farm recipes. */
    public static synchronized void farmRegistered(List<?> recipes) {
        currentFarm = List.copyOf(recipes);
        farmManager = null;
        retiredFarm.clear();
    }

    public static synchronized void farmRefreshed(IJeiRuntime runtime, List<?> recipes) {
        boolean update = !sameObjects(currentFarm, recipes) || farmManager != runtime.getRecipeManager();
        if (farmManager != null && farmManager != runtime.getRecipeManager()) {
            currentFarm = null;
            retiredFarm.clear();
        }
        retire(currentFarm, recipes, retiredFarm);
        currentFarm = List.copyOf(recipes);
        farmManager = runtime.getRecipeManager();
        if (update && runtime == JemiPlugin.runtime) EmiLifecycleCoordinator.runtimeAvailable();
    }

    public static synchronized void clearFarm() {
        currentFarm = null;
        farmManager = null;
        retiredFarm.clear();
    }

    /** Keep includeHidden (including valid hidden-ingredient recipes), remove only old generations. */
    public static <T> Stream<T> currentRecipes(IRecipeLookup<T> lookup, IRecipeType<T> type) {
        String id = type.getUid().toString();
        if (!CURRENT_CATEGORIES.contains(id)) return lookup.get();
        Set<Object> obsolete = identitySet();
        synchronized (CatalogReloadCompat.class) {
            IJeiRuntime runtime = JemiPlugin.runtime;
            IRecipeManager manager = runtime == null ? null : runtime.getRecipeManager();
            if (id.equals("easy_mob_farm:mob_farm")) {
                if (farmManager != null && farmManager == manager) obsolete.addAll(retiredFarm);
            } else {
                if (manager != null && manager == activeManager) {
                    Set<Object> known = retired.get(type);
                    if (known != null) obsolete.addAll(known);
                }
            }
        }
        LookupScope previous = lookupScope.get();
        lookupScope.set(new LookupScope(type, obsolete));
        try {
            // Native JEI builds its lazy stream synchronously here. The guarded hook attaches
            // the immutable retired-identity predicate before its value-based distinct stage.
            return lookup.get();
        } finally {
            if (previous == null) lookupScope.remove();
            else lookupScope.set(previous);
        }
    }

    /** Called only immediately before native PluginManager.getRecipes's original distinct(). */
    public static <T> Stream<T> beforeDistinct(Stream<T> recipes, IRecipeType<T> type) {
        LookupScope scope = lookupScope.get();
        if (scope == null || scope.type() != type || scope.obsolete().isEmpty()) return recipes;
        Set<Object> obsolete = scope.obsolete();
        // Capture the immutable snapshot, never consult ThreadLocal during lazy consumption.
        return recipes.filter(recipe -> !obsolete.contains(recipe));
    }
}
