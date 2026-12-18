package net.latrox.reforging.materialemi;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

/** Collapses only views with a proven signature, keeping the first actual recipe object. */
public final class RecipeViewDedup {
    private RecipeViewDedup() {}

    public static <R, K> List<R> collapse(List<R> recipes, Function<R, K> signature) {
        List<R> result = new ArrayList<>();
        Set<K> seen = new HashSet<>();
        for (R recipe : recipes) {
            K key = signature.apply(recipe);
            if (key == null || seen.add(key)) result.add(recipe);
        }
        return List.copyOf(result);
    }
}
