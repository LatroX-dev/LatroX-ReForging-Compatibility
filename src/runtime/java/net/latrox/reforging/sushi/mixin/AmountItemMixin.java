// SPDX-License-Identifier: MIT
// Adapted selected methods: Sushi Go Crafting by Buuz135, Copyright (c) 2018.
// ReForging integration Copyright (c) 2026 LatroX. See THIRD_PARTY_NOTICES.txt.
package net.latrox.reforging.sushi.mixin;

import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import net.latrox.reforging.sushi.FoodCompat;
import com.buuz135.sushigocrafting.api.IFoodIngredient;
import com.buuz135.sushigocrafting.api.impl.FoodAPI;
import com.buuz135.sushigocrafting.proxy.SushiContent;
import com.hrznstudio.titanium.api.ISpecialCreativeTabItem;
import com.mojang.datafixers.util.Pair;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundSource;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import java.awt.*;
import java.util.List;
import java.util.function.Consumer;
import com.buuz135.sushigocrafting.item.AmountItem;
import com.buuz135.sushigocrafting.item.SushiDataComponent;

@Mixin(value = AmountItem.class, remap = false)
public abstract class AmountItemMixin {

    @Inject(method = "combineStacks", at = @At("HEAD"), cancellable = true, require = 1)
    private static void reforging$combineHook(ItemStack first, ItemStack second, CallbackInfoReturnable<ItemStack> cir) { cir.setReturnValue(reforging$combine(first, second)); }
    @Inject(method = "finishUsingItem", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/food/FoodData;eat(Lnet/minecraft/world/food/FoodProperties;)V", shift = At.Shift.AFTER), require = 1)
    private void reforging$measuredSideEffects(ItemStack stack, Level level, LivingEntity entity, CallbackInfoReturnable<ItemStack> cir) { FoodCompat.measuredFoodEaten(stack, level, entity); }
    @Unique
    private static ItemStack reforging$combine(ItemStack first, ItemStack second) {
        if (!first.is(second.getItem()) || !FoodCompat.sameComponentsExceptAmount(first, second)) return null;
        if (first.getItem() instanceof AmountItem firstAmount && second.getItem() instanceof AmountItem secondAmount) {
            int total = firstAmount.getCurrentAmount(first) + secondAmount.getCurrentAmount(second);
            if (total > firstAmount.getMaxCombineAmount()) return null;
            first.set(SushiDataComponent.AMOUNT.get(), total);
            return first;
        }
        return null;
    }
}
