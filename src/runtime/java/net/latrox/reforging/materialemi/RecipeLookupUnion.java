package net.latrox.reforging.materialemi;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.Function;

/** Combines already registered recipes for a viewer lookup; never changes a recipe or index. */
public final class RecipeLookupUnion {
    private RecipeLookupUnion() {}

    public static <K, R> List<R> expand(List<R> original, K query, List<K> variants,
            Function<K, List<R>> lookup, BiFunction<List<R>, K, List<R>> prune) {
        List<R> result = new ArrayList<>();
        // Recipe IDs are not necessarily unique across wrappers. Keep distinct objects,
        // while suppressing one object returned under more than one equivalent item.
        Set<R> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        append(result, seen, prune.apply(original, query));
        for (K variant : variants) append(result, seen, prune.apply(lookup.apply(variant), variant));
        return List.copyOf(result);
    }

    private static <R> void append(List<R> result, Set<R> seen, List<R> recipes) {
        for (R recipe : recipes) if (seen.add(recipe)) result.add(recipe);
    }
}
