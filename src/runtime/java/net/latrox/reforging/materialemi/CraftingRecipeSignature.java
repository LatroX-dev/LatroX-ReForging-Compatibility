package net.latrox.reforging.materialemi;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Complete static layout of an ordinary shaped or shapeless crafting view. */
public record CraftingRecipeSignature(Object category, Class<?> recipeType, boolean shapeless,
        int width, int height, List<CookingRecipeSignature.Input> orderedSlots,
        Map<CookingRecipeSignature.Input, Integer> unorderedSlots, CookingRecipeSignature.Stack output) {
    public CraftingRecipeSignature {
        orderedSlots = List.copyOf(orderedSlots);
        unorderedSlots = Map.copyOf(unorderedSlots);
    }

    public static CraftingRecipeSignature shaped(Object category, Class<?> type, int width, int height,
            List<CookingRecipeSignature.Input> slots, CookingRecipeSignature.Stack output) {
        return new CraftingRecipeSignature(category, type, false, width, height, slots, Map.of(), output);
    }

    public static CraftingRecipeSignature shapeless(Object category, Class<?> type,
            List<CookingRecipeSignature.Input> slots, CookingRecipeSignature.Stack output) {
        Map<CookingRecipeSignature.Input, Integer> multiplicity = new LinkedHashMap<>();
        for (var slot : slots) multiplicity.merge(slot, 1, Integer::sum);
        return new CraftingRecipeSignature(category, type, true, 0, 0, List.of(), multiplicity, output);
    }
}
