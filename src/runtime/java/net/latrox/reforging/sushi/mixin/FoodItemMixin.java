// SPDX-License-Identifier: MIT
// Adapted selected methods: Sushi Go Crafting by Buuz135, Copyright (c) 2018.
// ReForging integration Copyright (c) 2026 LatroX. See THIRD_PARTY_NOTICES.txt.
package net.latrox.reforging.sushi.mixin;

import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import net.latrox.reforging.sushi.FoodCompat;
import com.buuz135.sushigocrafting.api.IFoodIngredient;
import com.buuz135.sushigocrafting.api.IFoodType;
import com.buuz135.sushigocrafting.api.IIngredientEffect;
import com.buuz135.sushigocrafting.api.impl.FoodAPI;
import com.buuz135.sushigocrafting.api.impl.effect.ModifyIngredientEffect;
import com.buuz135.sushigocrafting.util.TextUtil;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundSource;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.level.Level;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

import com.buuz135.sushigocrafting.item.FoodItem;
import com.buuz135.sushigocrafting.item.SushiItem;
@Mixin(value = FoodItem.class, remap = false)
public abstract class FoodItemMixin extends SushiItem {
    protected FoodItemMixin(Properties properties, String category) { super(properties, category); }
    @Inject(method = "finishUsingItem", at = @At("HEAD"), cancellable = true, require = 1)
    private void reforging$foodHook(ItemStack stack, Level level, LivingEntity entity, CallbackInfoReturnable<ItemStack> cir) { cir.setReturnValue(reforging$finishFood(stack, level, entity)); }
    @Unique
    private ItemStack reforging$finishFood(ItemStack stack, Level worldIn, LivingEntity entity) {
        if (entity instanceof Player player) {
            FoodItem.Info info = new FoodItem.Info(stack, true);
            // Materialize the actual roll's food value, then use vanilla's consume pipeline.
            // This lets QF modify nutrition once and preserves stats, consume advancements and effects.
            stack.set(net.minecraft.core.component.DataComponents.FOOD, new FoodProperties.Builder().nutrition((int) info.getHunger()).saturationModifier(info.getSaturation()).build());
            if (!worldIn.isClientSide()) {
                var quality = de.cadentem.quality_food.util.QualityUtils.getType(stack).value();
                info.getEffectInstances().forEach(effect -> de.cadentem.quality_food.util.FoodUtils.modifyEffect(effect, quality).ifPresent(player::addEffect));
            }
        }
        return super.finishUsingItem(stack, worldIn, entity);
    }
}
