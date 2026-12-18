package net.latrox.reforging.materialemi;

import dev.emi.emi.api.recipe.EmiRecipe;
import dev.emi.emi.api.stack.EmiIngredient;
import dev.emi.emi.api.stack.EmiStack;
import dev.emi.emi.api.stack.ItemEmiStack;
import dev.emi.emi.recipe.EmiCookingRecipe;
import java.util.HashSet;
import net.latrox.reforging.materialemi.mixin.CookingRecipeAccessor;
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
                || !(recipe instanceof CookingRecipeAccessor access)) return null;
        var nativeRecipe = access.reforging$getCookingRecipe();
        Class<?> type = nativeRecipe.getClass();
        if (type != SmeltingRecipe.class && type != BlastingRecipe.class && type != SmokingRecipe.class) return null;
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
        return new CookingRecipeSignature(recipe.getCategory(), type,
                new CookingRecipeSignature.Input(ingredient.getAmount(),
                        Float.floatToRawIntBits(ingredient.getChance()), alternatives),
                output,
                access.reforging$getFuelMultiplier(), access.reforging$isInfiniteBurn());
    }

    private static CookingRecipeSignature.Stack stackKey(EmiStack stack) {
        // Do not guess how special stacks or container/fluid remainders compare.
        if (stack.getClass() != ItemEmiStack.class || stack.isEmpty() || !stack.getRemainder().isEmpty()) return null;
        return new CookingRecipeSignature.Stack(stack.getId().toString(), stack.getAmount(),
                Float.floatToRawIntBits(stack.getChance()), stack.getComponentChanges());
    }
}
