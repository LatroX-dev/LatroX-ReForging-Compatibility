package net.latrox.reforging.movingdisplays.mixin;

import mezz.jei.api.IModPlugin;
import mezz.jei.api.recipe.advanced.IRecipeManagerPlugin;
import mezz.jei.api.registration.IRecipeRegistration;
import net.latrox.reforging.movingdisplays.CatalogIndex;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** Build the global display index once in JEI's recipe registration phase.
 * A missing or reordered callback leaves the supplier on its ordinary lazy path. */
@Mixin(targets = "net.p3pp3rf1y.sophisticatedstorageinmotion.compat.recipeviewers.jei.StorageInMotionJeiPlugin")
public abstract class RegisterDisplays implements IModPlugin {
    @Unique private CatalogIndex reforging$pendingIndex;

    @ModifyArg(method = "registerAdvanced", index = 0, require = 1, allow = 1,
            at = @At(value = "INVOKE", target = "Lmezz/jei/api/registration/IAdvancedRegistration;addRecipeManagerPlugin(Lmezz/jei/api/recipe/advanced/IRecipeManagerPlugin;)V"))
    private IRecipeManagerPlugin reforging$registerProvider(IRecipeManagerPlugin provider) {
        reforging$pendingIndex = provider instanceof CatalogIndex index ? index : null;
        return provider;
    }

    @Override public void registerRecipes(IRecipeRegistration registration) {
        IModPlugin.super.registerRecipes(registration);
        var pending = reforging$pendingIndex;
        reforging$pendingIndex = null;
        if (pending != null) pending.reforging$indexCraftingDisplays();
    }
}
