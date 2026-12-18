// SPDX-License-Identifier: MIT
// Adapted selected methods: Sushi Go Crafting by Buuz135, Copyright (c) 2018.
// ReForging integration Copyright (c) 2026 LatroX. See THIRD_PARTY_NOTICES.txt.
package net.latrox.reforging.sushi.mixin;

import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import net.latrox.reforging.sushi.FoodCompat;
import com.buuz135.sushigocrafting.SushiGoCrafting;
import com.buuz135.sushigocrafting.api.impl.FoodHelper;
import com.buuz135.sushigocrafting.compat.jei.categories.*;
import com.buuz135.sushigocrafting.item.FoodItem;
import com.buuz135.sushigocrafting.proxy.SushiContent;
import com.buuz135.sushigocrafting.recipe.CuttingBoardRecipe;
import com.buuz135.sushigocrafting.recipe.FermentingBarrelRecipe;
import com.hrznstudio.titanium.util.RecipeUtil;
import mezz.jei.api.IModPlugin;
import mezz.jei.api.JeiPlugin;
import mezz.jei.api.registration.IRecipeCatalystRegistration;
import mezz.jei.api.registration.IRecipeCategoryRegistration;
import mezz.jei.api.registration.IRecipeRegistration;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.block.entity.FurnaceBlockEntity;
import net.neoforged.neoforge.registries.DeferredHolder;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.stream.Collectors;
import com.buuz135.sushigocrafting.compat.jei.JEIModPlugin;

@Mixin(value = JEIModPlugin.class, remap = false)
public abstract class JeiRecipeMixin {

    @Inject(method = "registerRecipes", at = @At("HEAD"), cancellable = true, require = 1)
    private void reforging$recipesHook(IRecipeRegistration registration, CallbackInfo ci) { reforging$registerRecipes(registration); ci.cancel(); }
    @Unique
    private void reforging$registerRecipes(IRecipeRegistration registration) {
        registration.addRecipes(SushiRecipeTypes.RICE_COOKER, List.of(new RiceCookerCategory.RiceCookerRecipe()));
        registration.addRecipes(SushiRecipeTypes.ROLLER, FoodHelper.REGISTERED.values().stream().flatMap(Collection::stream).map(DeferredHolder::get).map(item -> (FoodItem) item).map(RollerCategory.Recipe::new).collect(Collectors.toList()));
        var map = net.latrox.reforging.sushi.ClientRecipes.recipes();
        var syncedCutting = map.byType(SushiContent.RecipeTypes.CUTTING_BOARD.get()).stream().map(RecipeHolder::value).toList();
        var syncedFermenting = map.byType(SushiContent.RecipeTypes.FERMENTING_BARREL.get()).stream().map(RecipeHolder::value).toList();
        registration.addRecipes(SushiRecipeTypes.FERMENTING_BARREL, syncedFermenting);
        registration.addRecipes(SushiRecipeTypes.CUTTING_BOARD, syncedCutting);
    }
}
