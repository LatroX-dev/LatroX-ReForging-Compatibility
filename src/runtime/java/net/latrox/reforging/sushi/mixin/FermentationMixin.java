// SPDX-License-Identifier: MIT
// Adapted selected methods: Sushi Go Crafting by Buuz135, Copyright (c) 2018.
// ReForging integration Copyright (c) 2026 LatroX. See THIRD_PARTY_NOTICES.txt.
package net.latrox.reforging.sushi.mixin;

import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import net.latrox.reforging.sushi.FoodCompat;
import com.buuz135.sushigocrafting.item.AmountItem;
import com.buuz135.sushigocrafting.proxy.SushiContent;
import com.buuz135.sushigocrafting.recipe.FermentingBarrelRecipe;
import com.hrznstudio.titanium.annotation.Save;
import com.hrznstudio.titanium.block.tile.ActiveTile;
import com.hrznstudio.titanium.component.fluid.FluidTankComponent;
import com.hrznstudio.titanium.component.inventory.InventoryComponent;
import com.hrznstudio.titanium.component.progress.ProgressBarComponent;
import com.hrznstudio.titanium.util.RecipeUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.transfer.fluid.FluidResource;
import net.neoforged.neoforge.transfer.transaction.Transaction;
import net.minecraft.world.item.crafting.Ingredient;
import com.buuz135.sushigocrafting.tile.machinery.FermentationBarrelTile;

@Mixin(value = FermentationBarrelTile.class, remap = false)
public abstract class FermentationMixin {

    @Shadow @Final private FluidTankComponent<FermentationBarrelTile> fluid;
    @Shadow @Final private InventoryComponent<FermentationBarrelTile> input;
    @Shadow @Final private InventoryComponent<FermentationBarrelTile> output;
    @Shadow public abstract boolean canStack(FermentingBarrelRecipe recipe);
    @Inject(method = "canStack", at = @At("HEAD"), cancellable = true, require = 1)
    private void reforging$separateBatches(FermentingBarrelRecipe recipe, CallbackInfoReturnable<Boolean> cir) { cir.setReturnValue(this.output.getStackInSlot(0).isEmpty()); }
    @Inject(method = "onFinish", at = @At("HEAD"), cancellable = true, require = 1)
    private void reforging$finishHook(CallbackInfo ci) { reforging$finish(); ci.cancel(); }
    @Unique
    private void reforging$finish() {
        RecipeUtil.getRecipes(((FermentationBarrelTile)(Object)this).getLevel(), (RecipeType<FermentingBarrelRecipe>) SushiContent.RecipeTypes.FERMENTING_BARREL.get()).stream()
                .filter(fermentingBarrelRecipe -> Ingredient.testOptionalIngredient(fermentingBarrelRecipe.getInput(), this.input.getStackInSlot(0))
                        && (fermentingBarrelRecipe.getFluid().isEmpty() || (fermentingBarrelRecipe.getFluid().is(this.fluid.getFluid().getFluid()) && this.fluid.getFluid().getAmount() >= fermentingBarrelRecipe.getFluid().getAmount()))
                        && (canStack(fermentingBarrelRecipe))
                )
                .findFirst()
                .ifPresent(fermentingBarrelRecipe -> {
                    ItemStack qualitySource = this.input.getStackInSlot(0);
                    ItemStack remaining = qualitySource.copy();
                    remaining.shrink(1);
                    try (Transaction transaction = Transaction.openRoot()) {
                        int amount = fermentingBarrelRecipe.getFluid().getAmount();
                        if (this.fluid.extractForced(FluidResource.of(fermentingBarrelRecipe.getFluid()), amount, transaction) != amount) {
                            throw new IllegalStateException("Fermentation barrel has insufficient fluid");
                        }
                        transaction.commit();
                    }
                    this.input.setStackInSlot(0, remaining);
                    if (fermentingBarrelRecipe.getOutput().getItem() instanceof AmountItem) {
                        ItemStack outputStack = this.output.getStackInSlot(0);
                        ItemStack recipeOutput = ((AmountItem) fermentingBarrelRecipe.getOutput().getItem()).random(null, ((FermentationBarrelTile)(Object)this).getLevel());
                        FoodCompat.preserve(recipeOutput, qualitySource);
                        if (outputStack.isEmpty()) {
                            this.output.setStackInSlot(0, recipeOutput);
                        } else {
                            AmountItem.combineStacks(outputStack, recipeOutput);
                        }
                    } else {
                        this.output.setStackInSlot(0, FoodCompat.preserve(fermentingBarrelRecipe.getOutput().copy(), qualitySource));
                    }

                });
    }
}
