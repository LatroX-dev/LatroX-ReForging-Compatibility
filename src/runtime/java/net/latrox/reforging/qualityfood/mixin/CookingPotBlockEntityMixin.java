package net.latrox.reforging.qualityfood.mixin;

import de.cadentem.quality_food.util.Utils;

import net.minecraft.core.BlockPos;

import net.minecraft.server.level.ServerLevel;

import net.minecraft.world.item.ItemStack;

import net.minecraft.world.item.crafting.RecipeHolder;

import net.minecraft.world.level.Level;

import net.minecraft.world.level.block.state.BlockState;

import net.neoforged.neoforge.items.ItemStackHandler;

import org.spongepowered.asm.mixin.Final;

import org.spongepowered.asm.mixin.Mixin;

import org.spongepowered.asm.mixin.Shadow;

import org.spongepowered.asm.mixin.injection.At;

import org.spongepowered.asm.mixin.injection.Inject;

import org.spongepowered.asm.mixin.injection.ModifyVariable;

import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import vectorwing.farmersdelight.common.block.entity.CookingPotBlockEntity;

import vectorwing.farmersdelight.common.crafting.CookingPotRecipe;

@Mixin(value = CookingPotBlockEntity.class, remap = false)

public abstract class CookingPotBlockEntityMixin {

    @Shadow @Final private ItemStackHandler inventory;

    /** Display particles to show how much quality the block has stored */

    @Inject(method = "cookingTick", at = @At("TAIL"), remap = false)

    private static void quality_food$handleParticles(final Level level, final BlockPos position, final BlockState state, final CookingPotBlockEntity blockEntity, final CallbackInfo callback) {

        if (level instanceof ServerLevel serverLevel) {

            Utils.sendParticles(serverLevel, blockEntity, position);

        }

    }

    /** Increment quality after cooking an item */

    @ModifyVariable(method = "processCooking", at = @At(value = "STORE"), name = "resultStack")

    private ItemStack quality_food$incrementQuality(final ItemStack resultStack, final RecipeHolder<CookingPotRecipe> recipe, final CookingPotBlockEntity cookingPot) {

        if (cookingPot.getLevel() != null) {

            // Quality Food 2.4.7 removed its public inventory collector. Read only
            // the six ingredient slots; bowls and finished meals are excluded.
            final java.util.List<ItemStack> ingredients = new java.util.ArrayList<>(6);
            for (int slot = 0; slot < 6; slot++) {
                final ItemStack ingredient = inventory.getStackInSlot(slot);
                if (Utils.isValidItem(ingredient)) ingredients.add(ingredient);
            }
            Utils.incrementQuality(cookingPot, ingredients, recipe.value().getResultItem());

        }

        return resultStack;

    }

}

