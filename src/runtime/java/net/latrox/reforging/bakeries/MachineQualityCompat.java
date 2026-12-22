package net.latrox.reforging.bakeries;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.NonNullList;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemStackTemplate;
import net.minecraft.world.item.crafting.RecipeInput;
import net.minecraft.world.Container;
import de.cadentem.quality_food.util.QualityUtils;
import de.cadentem.quality_food.util.Utils;
import de.cadentem.quality_food.core.codecs.Quality;
import de.cadentem.quality_food.core.attachments.LevelData;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.InteractionHand;
import com.renyigesai.bakeries.common.blocks.tank.FermentationTankBlock;

/** Pack integration: conversion never rerolls or upgrades ingredient quality. */
public final class MachineQualityCompat {
    private MachineQualityCompat() {}

    public static ItemStack transfer(ItemStack result, ItemStack input) {
        if (!result.isEmpty() && !input.isEmpty()) {
            QualityUtils.applyQuality(result, QualityUtils.getQuality(input));
        }
        return result;
    }

    public static ItemStack fromIngredients(ItemStack result, Iterable<ItemStack> inputs) {
        Quality selected = null;
        for (ItemStack input : inputs) {
            if (!Utils.isValidItem(input)) continue;
            Quality quality = QualityUtils.getQuality(input);
            if (quality.level() <= 0) return result;
            if (selected == null || quality.level() < selected.level()) selected = quality;
        }
        if (selected != null) QualityUtils.applyQuality(result, selected);
        return result;
    }

    public static ItemStack fromInput(ItemStack result, RecipeInput input) {
        List<ItemStack> ingredients = new ArrayList<>();
        for (int i = 0; i < input.size(); i++) ingredients.add(input.getItem(i));
        return fromIngredients(result, ingredients);
    }

    public static ItemStack fromContainer(ItemStack result, Container input, int slots) {
        List<ItemStack> ingredients = new ArrayList<>();
        int count = Math.min(slots, input.getContainerSize());
        for (int i = 0; i < count; i++) ingredients.add(input.getItem(i));
        return fromIngredients(result, ingredients);
    }

    public static NonNullList<ItemStackTemplate> knifeOutputs(NonNullList<ItemStackTemplate> outputs, ItemStack input) {
        NonNullList<ItemStackTemplate> result = NonNullList.create();
        for (ItemStackTemplate output : outputs) {
            result.add(ItemStackTemplate.fromNonEmptyStack(transfer(output.create(), input)));
        }
        return result;
    }

    public static boolean canMerge(ItemStack result, ItemStack existing) {
        return !result.isEmpty() && (existing.isEmpty()
            ? result.getCount() <= result.getMaxStackSize()
            : ItemStack.isSameItemSameComponents(result, existing)
                && existing.getCount() + result.getCount() <= existing.getMaxStackSize());
    }

    public static Quality capture(Level level, BlockPos position) {
        return LevelData.get(level, position);
    }

    public static ItemStack apply(ItemStack result, Quality quality) {
        if (quality.level() > 0) QualityUtils.applyQuality(result, quality);
        return result;
    }

    public static ItemStack brewed(ItemStack consumed, BlockEntity pot) {
        Level level = pot.getLevel();
        if (level != null && !level.isClientSide()) {
            Quality q = QualityUtils.getQuality(consumed);
            LevelData.set(level, pot.getBlockPos(), q.level() > 0 ? q : Quality.PLAYER_PLACED);
        }
        return consumed;
    }

    public static void rememberFlour(Level level, BlockPos pos, BlockState oldState, Player player, InteractionHand hand) {
        if (level.isClientSide()) return;
        Quality incoming = QualityUtils.getQuality(player.getItemInHand(hand));
        Quality old = LevelData.get(level, pos);
        Quality selected = oldState.getValue(FermentationTankBlock.FLOUR) == 0 || incoming.level() < old.level() ? incoming : old;
        LevelData.set(level, pos, selected.level() > 0 ? selected : Quality.PLAYER_PLACED);
    }

    public static boolean replaceKeepingQuality(Level level, BlockPos pos, BlockState state, int flags) {
        Quality quality = capture(level, pos);
        boolean changed = level.setBlock(pos, state, flags);
        if (changed && !level.isClientSide()) LevelData.set(level, pos, quality);
        return changed;
    }
}
