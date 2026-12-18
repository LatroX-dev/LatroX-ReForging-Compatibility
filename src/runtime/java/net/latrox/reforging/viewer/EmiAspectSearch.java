package net.latrox.reforging.viewer;

import dev.emi.emi.api.stack.EmiStack;
import dev.emi.emi.jemi.JemiStack;
import dev.emi.emi.runtime.EmiReloadManager;
import dev.emi.emi.search.EmiSearch;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;
import java.util.function.Predicate;

/** Private pack bridge. Never computes names or changes research knowledge. */
public final class EmiAspectSearch {
    private EmiAspectSearch() {}

    public static void refresh(Predicate<Object> affected) {
        int changed = invalidate(affected);
        if (changed > 0 && EmiReloadManager.isLoaded()) {
            EmiSearch.update();
        }
    }

    /** SEMI's normal unbaked path reads the current helper name and tooltip.
     * Copy/publish the identity cache so running searches never see a mutated set.
     * An ordinary future EMI bake restores a fresh cache with current knowledge.
     */
    public static int invalidate(Predicate<Object> affected) {
        Set<EmiStack> current = EmiSearch.bakedStacks;
        if (current == null || current.isEmpty()) return 0;
        Set<EmiStack> fresh = Collections.newSetFromMap(new IdentityHashMap<>());
        int changed = 0;
        for (EmiStack stack : current) {
            Object ingredient = stack instanceof JemiStack<?> jemi ? jemi.ingredient : stack.getItemStack();
            if (affected.test(ingredient)) changed++;
            else fresh.add(stack);
        }
        if (changed > 0) EmiSearch.bakedStacks = Collections.unmodifiableSet(fresh);
        return changed;
    }
}
