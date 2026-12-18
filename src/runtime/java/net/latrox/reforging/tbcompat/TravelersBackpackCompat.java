package net.latrox.reforging.tbcompat;

import com.tiviacz.travelersbackpack.attachment.AttachmentUtils;
import com.tiviacz.travelersbackpack.block.SleepingBagBlock;
import com.tiviacz.travelersbackpack.block.TravelersBackpackBlock;
import com.tiviacz.travelersbackpack.blockentity.BackpackBlockEntity;
import com.tiviacz.travelersbackpack.config.TravelersBackpackConfig;
import com.tiviacz.travelersbackpack.init.ModAdvancements;
import com.tiviacz.travelersbackpack.init.ModDataComponents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.attribute.BedRule;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.neoforged.neoforge.event.entity.player.PlayerWakeUpEvent;

/** Server-safe sleeping bag helpers for Traveler's Backpack 11.2.10. */
public final class TravelersBackpackCompat {
    private TravelersBackpackCompat() {}

    /**
     * Reliable replacement for quick-sleeping-bag placement/use when wearing a backpack:
     * - Uses authoritative server player position (also stepping up 1 block when standing on
     *   non-full blocks like slabs, carpets, dirt paths, farmland, snow layers, stairs or rails).
     * - Tries all 4 horizontal directions starting with the player's facing direction, preferring
     *   supported and unobstructed head/foot clearance.
     * - Closes the backpack container BEFORE starting sleep to prevent UI close/sleep races.
     * - Always cleans up temporary sleeping bag blocks on ANY sleep failure (even without message).
     */
    public static void quickUseSleepingBag(Player player, BlockPos unusedClientPos) {
        if (player == null) return;
        Level level = player.level();
        if (level.isClientSide() || !(player instanceof ServerPlayer serverPlayer)) return;
        if (!TravelersBackpackConfig.SERVER.backpackSettings.quickSleepingBag.get()) {
            serverPlayer.closeContainer();
            return;
        }
        ItemStack wearing = AttachmentUtils.getWearingBackpack(serverPlayer);
        if (wearing.isEmpty()) {
            serverPlayer.closeContainer();
            return;
        }
        int color = wearing.getOrDefault(ModDataComponents.SLEEPING_BAG_COLOR.get(), DyeColor.RED.getId());
        if (color == -1) {
            serverPlayer.closeContainer();
            return;
        }

        BlockPos footPos = resolveFootPosition(serverPlayer, level);
        if (footPos == null) {
            serverPlayer.sendSystemMessage(Component.translatable("action.travelersbackpack.deploy_sleeping_bag"));
            serverPlayer.closeContainer();
            return;
        }

        BedRule bedRule = level.environmentAttributes().getValue(EnvironmentAttributes.BED_RULE, footPos);
        if (bedRule.explodes()) {
            serverPlayer.sendSystemMessage(Component.translatable("action.travelersbackpack.deploy_sleeping_bag"));
            serverPlayer.closeContainer();
            return;
        }

        Direction chosenDir = chooseDirection(serverPlayer, level, footPos);
        if (chosenDir == null) {
            serverPlayer.sendSystemMessage(Component.translatable("action.travelersbackpack.deploy_sleeping_bag"));
            serverPlayer.closeContainer();
            return;
        }

        BlockPos headPos = footPos.relative(chosenDir);
        BlockState sleepingBag = BackpackBlockEntity.getProperSleepingBag(color);
        level.playSound(null, headPos, SoundEvents.WOOL_PLACE, SoundSource.BLOCKS, 0.5F, 1.0F);
        level.setBlock(footPos, sleepingBag
                .setValue(SleepingBagBlock.FACING, chosenDir)
                .setValue(SleepingBagBlock.PART, BedPart.FOOT)
                .setValue(SleepingBagBlock.CAN_DROP, false), 3);
        level.setBlock(headPos, sleepingBag
                .setValue(SleepingBagBlock.FACING, chosenDir)
                .setValue(SleepingBagBlock.PART, BedPart.HEAD)
                .setValue(SleepingBagBlock.CAN_DROP, false), 3);
        level.updateNeighborsAt(footPos, sleepingBag.getBlock());
        level.updateNeighborsAt(headPos, sleepingBag.getBlock());

        // Close backpack menu BEFORE entering sleep so ClientboundContainerClosePacket cannot
        // race against or dismiss the client's sleep screen.
        serverPlayer.closeContainer();

        serverPlayer.startSleepInBed(headPos)
                .ifLeft(problem -> {
                    if (problem.message() != null) {
                        serverPlayer.sendOverlayMessage(problem.message());
                    }
                    cleanupTemporarySleepingBag(level, footPos, headPos);
                })
                .ifRight(unit -> ModAdvancements.ACTION_TRIGGER.get().trigger(serverPlayer, "use_sleeping_bag"));
    }

    /** Cleans up temporary (CAN_DROP == false) quick sleeping bags reliably on wake-up. */
    public static boolean onPlayerWakeUp(PlayerWakeUpEvent event) {
        if (!TravelersBackpackConfig.SERVER.backpackSettings.quickSleepingBag.get()) return false;
        Player player = event.getEntity();
        Level level = player.level();
        if (level.isClientSide()) return false;

        BlockPos pos = player.getSleepingPos().orElse(player.blockPosition());
        BlockState state = level.getBlockState(pos);
        if (!(state.getBlock() instanceof SleepingBagBlock)) {
            BlockPos fallback = player.blockPosition();
            if (!fallback.equals(pos)) {
                pos = fallback;
                state = level.getBlockState(pos);
            }
        }
        if (!(state.getBlock() instanceof SleepingBagBlock)) return false;
        if (state.hasProperty(SleepingBagBlock.CAN_DROP) && state.getValue(SleepingBagBlock.CAN_DROP)) {
            return true;
        }
        Direction facing = state.getValue(SleepingBagBlock.FACING);
        BedPart part = state.getValue(SleepingBagBlock.PART);
        BlockPos backpackPos = pos.relative(facing.getOpposite(), part == BedPart.HEAD ? 2 : 1);
        if (level.getBlockState(backpackPos).getBlock() instanceof TravelersBackpackBlock) {
            return true;
        }
        BlockPos otherPos = pos.relative(part == BedPart.HEAD ? facing.getOpposite() : facing);
        cleanupTemporarySleepingBag(level, pos, otherPos);
        return true;
    }

    private static BlockPos resolveFootPosition(ServerPlayer player, Level level) {
        BlockPos base = player.blockPosition();
        if (isValidFootSpot(base, level)) return base;
        // Standing on a slab, carpet, dirt path, farmland, snow layer, stairs or rail:
        // player.blockPosition() points at that supporting block, so step up into the air block above.
        BlockPos above = base.above();
        if (isValidFootSpot(above, level)) return above;
        return null;
    }

    private static boolean isValidFootSpot(BlockPos pos, Level level) {
        if (!BackpackBlockEntity.canPlaceSleepingBag(pos, level)) return false;
        return hasSupport(pos.below(), level);
    }

    private static boolean hasSupport(BlockPos belowPos, Level level) {
        BlockState below = level.getBlockState(belowPos);
        return !below.isAir() && !(below.getBlock() instanceof LiquidBlock);
    }

    private static Direction chooseDirection(ServerPlayer player, Level level, BlockPos footPos) {
        Direction primary = player.getDirection();
        if (primary.getAxis().isVertical()) primary = Direction.NORTH;
        Direction[] candidates = new Direction[]{
                primary,
                primary.getClockWise(),
                primary.getCounterClockWise(),
                primary.getOpposite()
        };
        // Pass 1: fully supported under both ends AND clear headroom (avoids OBSTRUCTED failure).
        for (Direction dir : candidates) {
            BlockPos headPos = footPos.relative(dir);
            if (BackpackBlockEntity.canPlaceSleepingBag(headPos, level)
                    && hasSupport(headPos.below(), level)
                    && hasHeadroom(level, footPos.above())
                    && hasHeadroom(level, headPos.above())) {
                return dir;
            }
        }
        // Pass 2: clear headroom even if head overhangs (vanilla BedBlock behavior).
        for (Direction dir : candidates) {
            BlockPos headPos = footPos.relative(dir);
            if (BackpackBlockEntity.canPlaceSleepingBag(headPos, level)
                    && hasHeadroom(level, footPos.above())
                    && hasHeadroom(level, headPos.above())) {
                return dir;
            }
        }
        // Pass 3: any replaceable adjacent tile (matches vanilla Traveler's Backpack check).
        for (Direction dir : candidates) {
            BlockPos headPos = footPos.relative(dir);
            if (BackpackBlockEntity.canPlaceSleepingBag(headPos, level)) {
                return dir;
            }
        }
        return null;
    }

    private static boolean hasHeadroom(Level level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        return !state.isSuffocating(level, pos) && state.getCollisionShape(level, pos).isEmpty();
    }

    private static void cleanupTemporarySleepingBag(Level level, BlockPos a, BlockPos b) {
        clearIfTemporarySleepingBag(level, a);
        clearIfTemporarySleepingBag(level, b);
    }

    private static void clearIfTemporarySleepingBag(Level level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        if (state.getBlock() instanceof SleepingBagBlock
                && state.hasProperty(SleepingBagBlock.CAN_DROP)
                && !state.getValue(SleepingBagBlock.CAN_DROP)) {
            level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
        }
    }
}
