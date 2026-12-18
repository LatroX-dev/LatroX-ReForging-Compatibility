package net.latrox.reforging.bakeries;

import com.renyigesai.bakeries.api.blocks.AbstractPileBlock;
import com.renyigesai.bakeries.api.items.PileItem;
import com.renyigesai.bakeries.common.blocks.mix_block.MixBlock;
import com.renyigesai.bakeries.common.blocks.mix_block.MixBlockEntity;
import com.renyigesai.bakeries.common.init.BakeriesBlocks;
import de.cadentem.quality_food.core.attachments.LevelData;
import de.cadentem.quality_food.core.codecs.Quality;
import de.cadentem.quality_food.util.QualityUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/** Small bridge for Bakeries 1.0.0; uses QF's existing world attachment and native item component. */
public final class BlockQualityCompat {
    private BlockQualityCompat() {}

    public static Quality capture(Level level, BlockPos position) {
        return LevelData.get(level, position);
    }

    public static ItemStack apply(ItemStack stack, Quality quality) {
        if (quality.level() > 0) QualityUtils.applyQuality(stack, quality);
        return stack;
    }

    public static boolean storeAfterPlacement(boolean placed, ItemStack stack, Level level, BlockPos position) {
        if (placed && !level.isClientSide()) {
            Quality quality = QualityUtils.getQuality(stack);
            LevelData.set(level, position, quality.level() > 0 ? quality : Quality.PLAYER_PLACED);
        }
        return placed;
    }

    /** Partial piles have one quality. Never copy that quality onto a differently graded incoming item. */
    public static boolean sameQuality(Level level, BlockPos pos, ItemStack incoming) {
        Quality stored = capture(level, pos);
        Quality held = QualityUtils.getQuality(incoming);
        return stored.equals(held) || (stored.level() <= 0 && held.level() <= 0);
    }

    public static InteractionResult appendMix(Level level, BlockPos pos, Block block, Player player, UseOnContext context) {
        if (!(level.getBlockEntity(pos) instanceof MixBlockEntity mix)) return InteractionResult.FAIL;
        if (mix.getInventoryCount() >= mix.getInventory().getSlots()) return InteractionResult.PASS;
        if (level.isClientSide()) return InteractionResult.SUCCESS;
        // Copy every component, not just the quality: this also retains Bakeries' perfect-food state.
        if (!mix.addItem(context.getItemInHand().copyWithCount(1))) return InteractionResult.PASS;
        if (!player.getAbilities().instabuild) context.getItemInHand().shrink(1);
        if (block instanceof AbstractPileBlock pile) {
            level.playSound(null, pos, pile.getPlaceSound(), SoundSource.PLAYERS, .8F, .8F);
        }
        return InteractionResult.SUCCESS;
    }

    public static InteractionResult convertMix(PileItem item, BlockState oldState, Block incomingBlock,
            Level level, BlockPos pos, Player player, UseOnContext context) {
        if (!(oldState.getBlock() instanceof AbstractPileBlock pile)) return InteractionResult.PASS;
        int count = oldState.getValue(pile.getPileProperty());
        if (count >= pile.getMaxPile() || count >= 4) return InteractionResult.PASS;
        if (level.isClientSide()) return InteractionResult.SUCCESS;
        Quality quality = capture(level, pos); // Before setBlock removes the old QF attachment.
        ItemStack[] contents = new ItemStack[count + 1];
        for (int i = 0; i < count; i++) contents[i] = apply(new ItemStack(oldState.getBlock()), quality);
        contents[count] = context.getItemInHand().copyWithCount(1);
        BlockState mixed = BakeriesBlocks.MIX_BLOCK.get().defaultBlockState()
            .setValue(MixBlock.FACING, oldState.getValue(AbstractPileBlock.FACING));
        if (!level.setBlock(pos, mixed, 3)) return InteractionResult.FAIL;
        if (!(level.getBlockEntity(pos) instanceof MixBlockEntity mix)) {
            // Restore before consuming the held item if the expected native block entity could not be created.
            level.setBlock(pos, oldState, 3);
            LevelData.set(level, pos, quality);
            return InteractionResult.FAIL;
        }
        for (ItemStack stack : contents) {
            if (!mix.addItem(stack)) throw new IllegalStateException("Bakeries native mix inventory was smaller than four slots");
        }
        if (!player.getAbilities().instabuild) context.getItemInHand().shrink(1);
        level.playSound(null, pos, item.getPlaceSound(), SoundSource.PLAYERS, .8F, .8F);
        return InteractionResult.SUCCESS;
    }

    /** Called at the head of addPileBlock. Null keeps upstream's homogeneous-pile handling. */
    public static InteractionResult mixedQualityPile(PileItem item, BlockState state, Block incomingBlock,
            Level level, BlockPos pos, Player player, UseOnContext context) {
        if (level.isClientSide() || sameQuality(level, pos, context.getItemInHand())) return null;
        return convertMix(item, state, incomingBlock, level, pos, player, context);
    }

    /** Whole loaves/toasts lack per-item storage. A different grade must be placed alongside the pile. */
    public static boolean rejectDifferentWholeFood(BlockState state, Level level, BlockPos pos, ItemStack incoming) {
        return !level.isClientSide() && incoming.is(state.getBlock().asItem()) && !sameQuality(level, pos, incoming);
    }
}
