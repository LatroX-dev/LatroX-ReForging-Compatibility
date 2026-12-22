// SPDX-License-Identifier: MIT
// Copyright (c) 2026 LatroX
package net.latrox.reforging.sushi;

import com.buuz135.sushigocrafting.item.SushiDataComponent;
import com.hrznstudio.titanium.component.inventory.InventoryComponent;
import de.cadentem.quality_food.core.codecs.Quality;
import de.cadentem.quality_food.util.QualityUtils;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.transfer.ResourceHandlerUtil;
import net.neoforged.neoforge.transfer.item.ItemResource;
import net.neoforged.neoforge.transfer.item.PlayerInventoryWrapper;
import java.util.List;

/** Pack-owned integration. Inputs are sampled before consumption; output quality is fixed before extraction. */
public final class FoodCompat {
    private FoodCompat() {}

    /** Return a board ingredient or cut portion to main inventory, retaining any overflow in creative too. */
    public static void giveItemToPlayer(Player player, ItemStack stack) {
        Level level = player.level();
        if (stack.isEmpty() || level.isClientSide()) return;

        int count = stack.getCount();
        var slots = PlayerInventoryWrapper.of(player).getMainSlots();
        int inserted = ResourceHandlerUtil.insertStacking(slots, ItemResource.of(stack), count, null);
        double y = player.getY() + 0.5;
        if (inserted > 0) {
            var random = level.getRandom();
            float pitch = 2.0F * (1.0F + (random.nextFloat() - random.nextFloat()) * 0.7F);
            level.playSound(null, player.getX(), y, player.getZ(), SoundEvents.ITEM_PICKUP,
                    SoundSource.PLAYERS, 0.2F, pitch);
        }
        if (inserted < count) {
            ItemEntity drop = new ItemEntity(level, player.getX(), y, player.getZ(),
                    stack.copyWithCount(count - inserted));
            drop.setPickUpDelay(40);
            drop.setDeltaMovement(drop.getDeltaMovement().multiply(0.0, 1.0, 0.0));
            level.addFreshEntity(drop);
        }
    }

    public static ItemStack preserve(ItemStack output, ItemStack input) {
        if (!input.isEmpty()) QualityUtils.applyQuality(output, QualityUtils.getQuality(input));
        return output;
    }

    /** Boiling rice changes its form, not its quality. Mixing grades uses the weakest grain. */
    public static void minimumQuality(ItemStack output, InventoryComponent<?> input) {
        Quality selected = null;
        for (int i = 0; i < input.getSlots(); i++) {
            ItemStack stack = input.getStackInSlot(i);
            if (stack.isEmpty()) continue;
            Quality candidate = QualityUtils.getQuality(stack);
            if (selected == null || candidate.level() < selected.level()) selected = candidate;
        }
        if (selected != null) QualityUtils.applyQuality(output, selected);
    }

    /** Only the final assembly rolls crafting quality, just like an ordinary cooked dish. */
    public static void finishSushi(ItemStack output, List<ItemStack> ingredients, Player player, Level level) {
        var info = new com.buuz135.sushigocrafting.item.FoodItem.Info(output, false);
        output.set(net.minecraft.core.component.DataComponents.FOOD, new net.minecraft.world.food.FoodProperties.Builder().nutrition((int) info.getHunger()).saturationModifier(info.getSaturation()).build());
        QualityUtils.applyQuality(output, ingredients, player, level.registryAccess());
    }

    /** Measured ingredients use partial grams; keep vanilla side effects without consuming a whole bag. */
    public static void measuredFoodEaten(ItemStack stack, Level level, net.minecraft.world.entity.LivingEntity entity) {
        if (level.isClientSide()) return;
        if (entity instanceof net.minecraft.server.level.ServerPlayer player) {
            player.awardStat(net.minecraft.stats.Stats.ITEM_USED.get(stack.getItem()));
            net.minecraft.advancements.CriteriaTriggers.CONSUME_ITEM.trigger(player, stack);
        }
        var consumable = stack.get(net.minecraft.core.component.DataComponents.CONSUMABLE);
        if (consumable != null) consumable.onConsumeEffects().forEach(effect -> effect.apply(level, stack, entity));
        entity.gameEvent(net.minecraft.world.level.gameevent.GameEvent.EAT);
    }

    /** Amount is the sole aggregatable component; quality, names and all other metadata must match. */
    public static boolean sameComponentsExceptAmount(ItemStack first, ItemStack second) {
        if (first.isEmpty() || second.isEmpty()) return false;
        ItemStack a = first.copyWithCount(1);
        ItemStack b = second.copyWithCount(1);
        a.remove(SushiDataComponent.AMOUNT.get());
        b.remove(SushiDataComponent.AMOUNT.get());
        return ItemStack.isSameItemSameComponents(a, b);
    }
}
