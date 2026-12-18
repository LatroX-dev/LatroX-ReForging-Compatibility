package net.latrox.reforging.materialemi;

import dev.emi.emi.api.recipe.EmiRecipe;
import dev.emi.emi.api.recipe.EmiRecipeCategory;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Copies one screen's pages; recipe registration, indexes, favorites and planning are untouched. */
public final class RecipeDisplayViews {
    private RecipeDisplayViews() {}

    public static Map<EmiRecipeCategory, List<EmiRecipe>> collapsePages(
            Map<EmiRecipeCategory, List<EmiRecipe>> pages) {
        Map<EmiRecipeCategory, List<EmiRecipe>> result = new LinkedHashMap<>();
        pages.forEach((category, recipes) -> result.put(category,
                RecipeViewDedup.collapse(recipes, RecipeDisplayViews::signature)));
        return result;
    }

    private static Object signature(EmiRecipe recipe) {
        Object cooking = CookingRecipeViews.signature(recipe);
        if (cooking != null) return cooking;
        Object crafting = CraftingRecipeViews.signature(recipe);
        return crafting != null ? crafting : MachineRecipeViews.signature(recipe);
    }
}
