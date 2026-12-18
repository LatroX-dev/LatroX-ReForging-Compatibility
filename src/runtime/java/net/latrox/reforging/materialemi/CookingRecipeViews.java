package net.latrox.reforging.materialemi;

import dev.emi.emi.api.recipe.EmiRecipe;
import dev.emi.emi.api.recipe.VanillaEmiRecipeCategories;
import dev.emi.emi.api.stack.EmiIngredient;
import dev.emi.emi.api.stack.EmiStack;
import dev.emi.emi.api.stack.ItemEmiStack;
import dev.emi.emi.recipe.EmiCookingRecipe;
import java.util.HashSet;
import net.minecraft.world.item.crafting.AbstractCookingRecipe;
import net.minecraft.world.item.crafting.BlastingRecipe;
import net.minecraft.world.item.crafting.SmeltingRecipe;
import net.minecraft.world.item.crafting.SmokingRecipe;

/** Groups equivalent cooking cards for display; real recipes retain their original XP and time. */
public final class CookingRecipeViews {
    private CookingRecipeViews() {}

    public static CookingRecipeSignature signature(EmiRecipe recipe) {
        if (recipe.getClass() != EmiCookingRecipe.class
                || !NativeRecipeClassGuard.supports(NativeRecipeClassGuard.COOKING)
                || !NativeRecipeClassGuard.supports(NativeRecipeClassGuard.RECIPE)
                || !NativeRecipeClassGuard.supports(NativeRecipeClassGuard.VANILLA_PROVIDER)) return null;
        var backing = recipe.getBackingRecipe();
        if (backing == null || !(backing.value() instanceof AbstractCookingRecipe nativeRecipe)) return null;
        Class<?> type = nativeRecipe.getClass();
        // Both reviewed VanillaPlugin versions construct exactly these three ordinary,
        // fuel-consuming categories. Preserve campfire and custom cards individually.
        var category = recipe.getCategory();
        int fuelMultiplier;
        if (type == SmeltingRecipe.class && category == VanillaEmiRecipeCategories.SMELTING) {
            fuelMultiplier = 1;
        } else if ((type == BlastingRecipe.class && category == VanillaEmiRecipeCategories.BLASTING)
                || (type == SmokingRecipe.class && category == VanillaEmiRecipeCategories.SMOKING)) {
            fuelMultiplier = 2;
        } else {
            return null;
        }
        // A custom ingredient can have conditions that its displayed alternatives
        // cannot represent. Such recipes, and all unknown machine classes, stay separate.
        if (nativeRecipe.input().isCustom() || !nativeRecipe.input().isSimple()
                || !recipe.getCatalysts().isEmpty()
                || recipe.getInputs().size() != 1 || recipe.getOutputs().size() != 1) return null;
        EmiIngredient ingredient = recipe.getInputs().getFirst();
        HashSet<CookingRecipeSignature.Stack> alternatives = new HashSet<>();
        for (EmiStack stack : ingredient.getEmiStacks()) {
            var key = stackKey(stack);
            if (key == null) return null;
            alternatives.add(key);
        }
        var output = stackKey(recipe.getOutputs().getFirst());
        if (alternatives.isEmpty() || output == null) return null;
        return new CookingRecipeSignature(category, type,
                new CookingRecipeSignature.Input(ingredient.getAmount(),
                        Float.floatToRawIntBits(ingredient.getChance()), alternatives),
                output,
                fuelMultiplier, false);
    }

    private static CookingRecipeSignature.Stack stackKey(EmiStack stack) {
        // Do not guess how special stacks or container/fluid remainders compare.
        if (stack.getClass() != ItemEmiStack.class || stack.isEmpty() || !stack.getRemainder().isEmpty()) return null;
        return new CookingRecipeSignature.Stack(stack.getId().toString(), stack.getAmount(),
                Float.floatToRawIntBits(stack.getChance()), stack.getComponentChanges());
    }
}
