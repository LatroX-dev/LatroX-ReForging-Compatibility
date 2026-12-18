package net.latrox.reforging.materialemi;

import dev.emi.emi.api.recipe.EmiRecipe;
import dev.emi.emi.api.stack.EmiIngredient;
import dev.emi.emi.api.stack.EmiStack;
import dev.emi.emi.api.stack.ItemEmiStack;
import dev.emi.emi.recipe.EmiShapedRecipe;
import dev.emi.emi.recipe.EmiShapelessRecipe;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.item.crafting.ShapelessRecipe;

/** Only exact native crafting wrappers with ordinary backing ingredients can collapse. */
public final class CraftingRecipeViews {
    private static final CookingRecipeSignature.Input EMPTY_SLOT =
            new CookingRecipeSignature.Input(0, 0, Set.of());

    private CraftingRecipeViews() {}

    public static Object signature(EmiRecipe recipe) {
        Class<?> viewType = recipe.getClass();
        if (viewType != EmiShapedRecipe.class && viewType != EmiShapelessRecipe.class) return null;
        String guard = viewType == EmiShapedRecipe.class
                ? NativeRecipeClassGuard.SHAPED : NativeRecipeClassGuard.SHAPELESS;
        if (!NativeRecipeClassGuard.supports(NativeRecipeClassGuard.CRAFTING)
                || !NativeRecipeClassGuard.supports(NativeRecipeClassGuard.RECIPE)
                || !NativeRecipeClassGuard.supports(guard)) return null;
        if (!recipe.getCatalysts().isEmpty() || recipe.getOutputs().size() != 1) return null;
        var backing = recipe.getBackingRecipe();
        if (backing == null) return null;
        var output = stackKey(recipe.getOutputs().getFirst());
        if (output == null) return null;
        List<CookingRecipeSignature.Input> slots = new ArrayList<>();
        if (viewType == EmiShapedRecipe.class) {
            if (backing.value().getClass() != ShapedRecipe.class) return null;
            var nativeRecipe = (ShapedRecipe) backing.value();
            int width = nativeRecipe.getWidth(), height = nativeRecipe.getHeight();
            if (width < 1 || width > 3 || height < 1 || height > 3 || recipe.getInputs().size() != 9) return null;
            for (var ingredient : nativeRecipe.getIngredients()) {
                if (ingredient.isPresent() && !ordinary(ingredient.get())) return null;
            }
            for (var input : recipe.getInputs()) {
                // The exact native wrapper pads its 3x3 grid with this sentinel.
                var key = input == EmiStack.EMPTY ? EMPTY_SLOT : inputKey(input);
                if (key == null) return null;
                slots.add(key);
            }
            return CraftingRecipeSignature.shaped(recipe.getCategory(), ShapedRecipe.class,
                    width, height, slots, output);
        }
        if (backing.value().getClass() != ShapelessRecipe.class) return null;
        var nativeRecipe = (ShapelessRecipe) backing.value();
        var nativeInputs = nativeRecipe.placementInfo().ingredients();
        if (nativeInputs.isEmpty() || nativeInputs.size() > 9 || nativeInputs.size() != recipe.getInputs().size()) return null;
        for (var ingredient : nativeInputs) if (!ordinary(ingredient)) return null;
        for (var input : recipe.getInputs()) {
            var key = inputKey(input);
            if (key == null) return null;
            slots.add(key);
        }
        return CraftingRecipeSignature.shapeless(recipe.getCategory(), ShapelessRecipe.class, slots, output);
    }

    private static boolean ordinary(Ingredient ingredient) {
        return ingredient.isSimple() && !ingredient.isCustom();
    }

    private static CookingRecipeSignature.Input inputKey(EmiIngredient ingredient) {
        if (ingredient.isEmpty()) return null;
        Set<CookingRecipeSignature.Stack> alternatives = new HashSet<>();
        for (var stack : ingredient.getEmiStacks()) {
            var key = stackKey(stack);
            if (key == null) return null;
            alternatives.add(key);
        }
        if (alternatives.isEmpty()) return null;
        return new CookingRecipeSignature.Input(ingredient.getAmount(),
                Float.floatToRawIntBits(ingredient.getChance()), alternatives);
    }

    private static CookingRecipeSignature.Stack stackKey(EmiStack stack) {
        // Container returns and specialized stacks require a separate reviewed adapter.
        if (stack.getClass() != ItemEmiStack.class || stack.isEmpty() || !stack.getRemainder().isEmpty()) return null;
        return new CookingRecipeSignature.Stack(stack.getId().toString(), stack.getAmount(),
                Float.floatToRawIntBits(stack.getChance()), stack.getComponentChanges());
    }
}
