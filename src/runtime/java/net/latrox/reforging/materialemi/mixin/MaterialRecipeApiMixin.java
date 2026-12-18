package net.latrox.reforging.materialemi.mixin;

import dev.emi.emi.api.EmiApi;
import dev.emi.emi.api.recipe.EmiRecipe;
import dev.emi.emi.api.recipe.EmiRecipeCategory;
import dev.emi.emi.api.stack.EmiIngredient;
import dev.emi.emi.api.stack.EmiStack;
import java.util.List;
import java.util.Map;
import net.latrox.reforging.materialemi.RecipeDisplayViews;
import net.latrox.reforging.materialemi.MaterialRecipeLookup;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Restrict expansion to display requests; do not alter the manager used for crafting. */
@Mixin(value = EmiApi.class, remap = false)
public abstract class MaterialRecipeApiMixin {
    @Shadow
    private static List<EmiRecipe> pruneSources(List<EmiRecipe> recipes, EmiStack query) {
        throw new AssertionError("Mixin shadow");
    }

    @Shadow
    private static List<EmiRecipe> pruneUses(List<EmiRecipe> recipes, EmiIngredient query) {
        throw new AssertionError("Mixin shadow");
    }

    @Redirect(method = "displayRecipes(Ldev/emi/emi/api/stack/EmiIngredient;)V",
            at = @At(value = "INVOKE", target = "Ldev/emi/emi/api/EmiApi;pruneSources(Ljava/util/List;Ldev/emi/emi/api/stack/EmiStack;)Ljava/util/List;"),
            require = 1, expect = 1, allow = 1)
    private static List<EmiRecipe> reforging$materialSources(List<EmiRecipe> recipes, EmiStack query) {
        return MaterialRecipeLookup.sources(recipes, query, MaterialRecipeApiMixin::pruneSources);
    }

    @Redirect(method = "displayUses(Ldev/emi/emi/api/stack/EmiIngredient;)V",
            at = @At(value = "INVOKE", target = "Ldev/emi/emi/api/EmiApi;pruneUses(Ljava/util/List;Ldev/emi/emi/api/stack/EmiIngredient;)Ljava/util/List;"),
            require = 1, expect = 1, allow = 1)
    private static List<EmiRecipe> reforging$materialUses(List<EmiRecipe> recipes, EmiIngredient query) {
        return MaterialRecipeLookup.uses(recipes, query, MaterialRecipeApiMixin::pruneUses);
    }

    @ModifyVariable(method = "setPages(Ljava/util/Map;Ldev/emi/emi/api/stack/EmiIngredient;)V",
            at = @At("HEAD"), argsOnly = true, ordinal = 0, require = 1, expect = 1, allow = 1)
    private static Map<EmiRecipeCategory, List<EmiRecipe>> reforging$distinctViews(
            Map<EmiRecipeCategory, List<EmiRecipe>> pages) {
        return RecipeDisplayViews.collapsePages(pages);
    }
}
