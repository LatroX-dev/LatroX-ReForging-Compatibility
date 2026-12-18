package net.latrox.reforging.resourcecompat.mixin;

import net.minecraft.world.item.crafting.RecipeBookCategories;
import net.minecraft.world.item.crafting.RecipeBookCategory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Supply the category expected by Modonomicon when building Occultism's special recipe displays. */
@Pseudo
@Mixin(targets = {
        "com.klikli_dev.occultism.crafting.recipe.SpiritFireRecipe",
        "com.klikli_dev.occultism.crafting.recipe.SingleInputRecipe"
}, remap = false)
public abstract class OccultismBookCategoryMixin {
    @Inject(method = "recipeBookCategory()Lnet/minecraft/world/item/crafting/RecipeBookCategory;",
            at = @At("RETURN"), cancellable = true, require = 0, remap = false)
    private void reforging$supplySpiritCategory(CallbackInfoReturnable<RecipeBookCategory> callback) {
        if (callback.getReturnValue() != null) return;
        // SpiritTradeRecipe inherits the getter from SingleInputRecipe. Leave its siblings untouched.
        String type = getClass().getName();
        if (type.equals("com.klikli_dev.occultism.crafting.recipe.SpiritFireRecipe")
                || type.equals("com.klikli_dev.occultism.crafting.recipe.SpiritTradeRecipe")) {
            callback.setReturnValue(RecipeBookCategories.CRAFTING_MISC);
        }
    }
}
