package net.latrox.reforging.materialemi;

import dev.emi.emi.api.EmiApi;
import dev.emi.emi.api.recipe.EmiRecipe;
import dev.emi.emi.api.stack.EmiIngredient;
import dev.emi.emi.api.stack.EmiStack;
import dev.emi.emi.api.stack.ItemEmiStack;
import dev.emi.emi.runtime.EmiFavorite;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;
import net.minecraft.resources.Identifier;

/** Expands only the final UI query. EMI's recipe manager and crafting planner stay native. */
public final class MaterialRecipeLookup {
    private static volatile Map<Identifier, List<EmiStack>> groups = Map.of();

    private MaterialRecipeLookup() {}

    static void replaceGroups(Map<Identifier, List<EmiStack>> replacement) {
        groups = Map.copyOf(replacement);
    }

    private static List<EmiStack> variants(EmiIngredient ingredient) {
        // Normal favorites are transparent for navigation. Tags, alternative ingredient
        // lists and foreign stack implementations retain EMI's exact native behavior.
        if (ingredient instanceof EmiFavorite favorite) ingredient = favorite.getStack();
        if (!(ingredient instanceof EmiStack query) || query.getClass() != ItemEmiStack.class
                || query.isEmpty() || !query.getComponentChanges().isEmpty()) return List.of();
        return groups.getOrDefault(query.getId(), List.of()).stream()
                .map(stack -> stack.copy().setAmount(query.getAmount())).toList();
    }

    public static List<EmiRecipe> sources(List<EmiRecipe> original, EmiStack query,
            BiFunction<List<EmiRecipe>, EmiStack, List<EmiRecipe>> nativePrune) {
        List<EmiStack> variants = variants(query);
        if (variants.isEmpty()) return nativePrune.apply(original, query);
        return RecipeLookupUnion.expand(original, query, variants,
                EmiApi.getRecipeManager()::getRecipesByOutput, nativePrune);
    }

    public static List<EmiRecipe> uses(List<EmiRecipe> original, EmiIngredient query,
            BiFunction<List<EmiRecipe>, EmiIngredient, List<EmiRecipe>> nativePrune) {
        List<EmiStack> variants = variants(query);
        if (variants.isEmpty()) return nativePrune.apply(original, query);
        List<EmiIngredient> ingredients = List.copyOf(variants);
        return RecipeLookupUnion.expand(original, query, ingredients,
                ingredient -> EmiApi.getRecipeManager().getRecipesByInput(ingredient.getEmiStacks().getFirst()),
                nativePrune);
    }
}
