// SPDX-License-Identifier: MIT
// Adapted selected methods: Sushi Go Crafting by Buuz135, Copyright (c) 2018.
// ReForging integration Copyright (c) 2026 LatroX. See THIRD_PARTY_NOTICES.txt.
package net.latrox.reforging.sushi.mixin;

import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import net.latrox.reforging.sushi.FoodCompat;
import com.buuz135.sushigocrafting.item.AmountItem;
import com.buuz135.sushigocrafting.item.SushiDataComponent;
import com.buuz135.sushigocrafting.proxy.SushiContent;
import com.google.common.collect.Lists;
import net.minecraft.core.HolderLookup;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingBookCategory;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CustomRecipe;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.level.Level;
import java.util.List;
import com.buuz135.sushigocrafting.recipe.CombineAmountItemRecipe;

@Mixin(value = CombineAmountItemRecipe.class, remap = false)
public abstract class CombineRecipeMixin {

    @Inject(method = "stackMatches", at = @At("HEAD"), cancellable = true, require = 1)
    private static void reforging$matchesHook(ItemStack first, ItemStack second, CallbackInfoReturnable<Boolean> cir) { cir.setReturnValue(reforging$matches(first, second)); }
    @Inject(method = "getResult", at = @At("HEAD"), cancellable = true, require = 1)
    private static void reforging$resultHook(List<ItemStack> list, CallbackInfoReturnable<ItemStack> cir) { cir.setReturnValue(reforging$result(list)); }
    @Unique
    private static boolean reforging$matches(ItemStack first, ItemStack second) {
        return FoodCompat.sameComponentsExceptAmount(first, second) && first.getItem() == second.getItem() && first.getCount() == 1 && second.getCount() == 1 && first.getItem() instanceof AmountItem && ((AmountItem) first.getItem()).getCurrentAmount(first) + ((AmountItem) second.getItem()).getCurrentAmount(second) <= ((AmountItem) first.getItem()).getMaxCombineAmount();
    }
    @Unique
    private static ItemStack reforging$result(List<ItemStack> list) {
        if (list.size() == 2) {
            ItemStack first = list.get(0);
            ItemStack second = list.get(1);
            if (reforging$matches(first, second)) {
                ItemStack output = first.copy();
                output.set(SushiDataComponent.AMOUNT.get(), Math.min(((AmountItem) first.getItem()).getMaxCombineAmount(), ((AmountItem) first.getItem()).getCurrentAmount(first) + ((AmountItem) second.getItem()).getCurrentAmount(second)));
                return output;
            }
        }
        return ItemStack.EMPTY;
    }
}
