package net.latrox.reforging.movingdisplays.mixin;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import mezz.jei.api.constants.RecipeTypes;
import mezz.jei.api.recipe.types.IRecipeType;
import net.latrox.reforging.movingdisplays.Representatives;
import net.latrox.reforging.movingdisplays.CatalogIndex;
import net.latrox.reforging.movingdisplays.SelectionPlan;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.p3pp3rf1y.sophisticatedcore.compat.recipeviewers.common.CraftingDisplayView;
import net.p3pp3rf1y.sophisticatedcore.compat.recipeviewers.common.IRecipeViewerDisplayCatalog;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets = "net.p3pp3rf1y.sophisticatedcore.compat.recipeviewers.jei.CraftingDisplayCatalogRecipeManagerPluginCompat")
public abstract class GlobalDisplays implements CatalogIndex {
    @Shadow @Final private Supplier<IRecipeViewerDisplayCatalog> catalogSupplier;
    @Shadow private static List<RecipeHolder<CraftingRecipe>> distinctRecipes(List<RecipeHolder<CraftingRecipe>> recipes) {
        throw new AssertionError();
    }
    @Unique private AtomicReference<SelectionPlan> reforging$selection;

    // Initializers on mixin fields depend on debug line tables. Our companion
    // is compiled without them. Publish the initial generation on first use.
    @Unique
    private synchronized AtomicReference<SelectionPlan> reforging$plans() {
        if (reforging$selection == null) reforging$selection = new AtomicReference<>(new SelectionPlan());
        return reforging$selection;
    }

    @Inject(method = "clearCaches()V", at = @At("HEAD"), require = 1, allow = 1)
    private void reforging$invalidate(CallbackInfo ci) {
        reforging$plans().set(new SelectionPlan());
    }

    @Inject(method = "getRecipes(Lmezz/jei/api/recipe/types/IRecipeType;)Ljava/util/List;",
            require = 1, allow = 1, at = @At("HEAD"), cancellable = true)
    private void reforging$global(IRecipeType<?> type, CallbackInfoReturnable<List<RecipeHolder<CraftingRecipe>>> cir) {
        if (!RecipeTypes.CRAFTING.equals(type)) return;
        cir.setReturnValue(reforging$lookup(false));
    }

    @Override public void reforging$indexCraftingDisplays() {
        reforging$lookup(true);
    }

    @Unique
    private List<RecipeHolder<CraftingRecipe>> reforging$lookup(boolean registering) {
        var generation = reforging$plans().get();
        var catalog = catalogSupplier.get();
        var views = catalog.getGlobalCraftingDisplays();
        var entries = registering ? null : generation.replay(catalog, views);
        if (entries == null) {
            entries = distinctRecipes(reforging$all(Representatives.select(views)));
            var plan = SelectionPlan.capture(catalog, views, entries);
            if (plan != null) reforging$plans().compareAndSet(generation, plan);
        }
        return entries;
    }

    @Unique
    private static List<RecipeHolder<CraftingRecipe>> reforging$all(List<CraftingDisplayView> views) {
        var all = new ArrayList<RecipeHolder<CraftingRecipe>>();
        for (var view : views) for (var variant : view.variants()) all.add(view.spec().recipeHolder(variant));
        return all;
    }
}
