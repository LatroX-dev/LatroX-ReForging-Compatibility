package net.latrox.reforging.tbcompat;

import com.mojang.logging.LogUtils;
import com.tiviacz.travelersbackpack.TravelersBackpack;
import com.tiviacz.travelersbackpack.attachment.AttachmentUtils;
import com.tiviacz.travelersbackpack.block.TravelersBackpackBlock;
import com.tiviacz.travelersbackpack.blockentity.BackpackBlockEntity;
import com.tiviacz.travelersbackpack.config.TravelersBackpackConfig;
import com.tiviacz.travelersbackpack.inventory.BackpackWrapper;
import com.tiviacz.travelersbackpack.inventory.menu.BackpackItemMenu;
import com.tiviacz.travelersbackpack.item.TravelersBackpackItem;
import java.lang.reflect.Method;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.TriState;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.AdventureModePredicate;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.item.enchantment.EnchantmentEffectComponents;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DispenserBlock;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.SupportType;
import net.minecraft.world.level.block.entity.Hopper;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.pattern.BlockInWorld;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.CommonHooks;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.Tags;
import net.neoforged.neoforge.common.util.BlockSnapshot;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.block.BreakBlockEvent;
import net.neoforged.neoforge.transfer.item.ItemResource;
import org.slf4j.Logger;
import top.theillusivec4.curios.api.CuriosApi;
import top.theillusivec4.curios.api.SlotContext;
import top.theillusivec4.curios.api.SlotResult;
import top.theillusivec4.curios.api.common.inventory.CuriosResourceHandler;
import top.theillusivec4.curios.api.event.CurioCanUnequipEvent;
import top.theillusivec4.curios.api.type.capability.ICuriosItemHandler;
import top.theillusivec4.curios.api.type.inventory.ICurioStacksHandler;
import top.theillusivec4.curios.api.type.inventory.IDynamicStackHandler;

/**
 * Restores Shift+Right-Click ground placement (rightClickUnequip) and Shift+Right-Click pickup
 * (rightClickEquip) for Traveler's Backpack when Curios back-slot integration is active, honoring
 * NeoForge placement/break vetoes, Adventure mode rules, Curios equip/unequip vetoes, and
 * full state reconciliation on failure or exception.
 */
@EventBusSubscriber(modid = "reforging_tb_compat")
public final class TravelersBackpackCuriosHandler {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static volatile Boolean modsPresent;
    private static volatile Method cachedGetPlayersUsing;
    private static volatile boolean getPlayersUsingResolved;

    private TravelersBackpackCuriosHandler() {}

    private static boolean modsLoaded() {
        Boolean cached = modsPresent;
        if (cached != null) return cached;
        ModList list = ModList.get();
        if (list == null) return false;
        boolean loaded = list.isLoaded("travelersbackpack") && list.isLoaded("curios");
        modsPresent = loaded;
        return loaded;
    }

    private static boolean useDenied(PlayerInteractEvent.RightClickBlock event) {
        return event.getUseBlock() == TriState.FALSE || event.getUseItem() == TriState.FALSE;
    }

    /**
     * Runs at HIGH priority on placed Traveler's Backpacks so:
     * 1) World/Adventure/claim break permissions (mayInteract, mayBuild, CommonHooks.fireBlockBreak)
     *    are enforced BEFORE either Curios pickup OR Traveler's Backpack's NORMAL-priority
     *    hand-pickup fallback can remove the block.
     * 2) When allowed and a free active Curios slot is available, re-equips directly into Curios;
     *    otherwise falls through cleanly to upstream's hand-pickup fallback.
     */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onRightClickPlacedBackpack(PlayerInteractEvent.RightClickBlock event) {
        if (!modsLoaded()) return;
        if (event.isCanceled() || event.getHand() != InteractionHand.MAIN_HAND) return;
        Player player = event.getEntity();
        if (player == null || !player.isShiftKeyDown() || !player.getMainHandItem().isEmpty()) {
            return;
        }

        try {
            if (!TravelersBackpack.enableCurios()) return;
            Level level = event.getLevel();
            BlockPos clickedPos = event.getPos();
            BlockState clickedState = level.getBlockState(clickedPos);
            if (!(clickedState.getBlock() instanceof TravelersBackpackBlock)) return;
            if (!(level.getBlockEntity(clickedPos) instanceof BackpackBlockEntity blockEntity)) return;

            // Enforce spectator & break permissions uniformly BEFORE deciding between Curios pickup and hand fallback.
            if (useDenied(event) || player.isSpectator() || !level.mayInteract(player, clickedPos) || !player.getAbilities().mayBuild) {
                event.setCanceled(true);
                event.setCancellationResult(InteractionResult.FAIL);
                return;
            }
            if (!level.isClientSide() && player instanceof ServerPlayer serverPlayer) {
                BreakBlockEvent breakEvent = CommonHooks.fireBlockBreak(
                        level, serverPlayer.gameMode.getGameModeForPlayer(), serverPlayer, clickedPos, clickedState);
                // Do not fall through to the normal hand pickup if a viewer still holds this container.
                if (breakEvent.isCanceled() || level.getBlockEntity(clickedPos) != blockEntity
                        || hasPlayersUsing(blockEntity.getWrapper())) {
                    event.setCanceled(true);
                    event.setCancellationResult(InteractionResult.FAIL);
                    return;
                }
            }

            tryEquipIntoCurios(event, player, level, clickedPos, clickedState, blockEntity);
        } catch (LinkageError ex) {
            LOGGER.warn("[ReForging TB] Skipping Curios right-click pickup bridge due to upstream API change", ex);
        }
    }

    /**
     * Runs at NORMAL priority to place a worn Traveler's Backpack from the Curios slot onto the
     * ground via Shift+Right-Click with an empty main hand, preserving upstream block interactions
     * and higher-priority protection handlers.
     */
    @SubscribeEvent(priority = EventPriority.NORMAL)
    public static void onRightClickGroundPlace(PlayerInteractEvent.RightClickBlock event) {
        if (!modsLoaded()) return;
        if (event.isCanceled() || useDenied(event) || event.getHand() != InteractionHand.MAIN_HAND) return;
        Player player = event.getEntity();
        if (player == null || player.isSpectator() || !player.isShiftKeyDown() || !player.getMainHandItem().isEmpty()) {
            return;
        }

        try {
            if (!TravelersBackpack.enableCurios()) return;
            Level level = event.getLevel();
            BlockPos clickedPos = event.getPos();
            BlockState clickedState = level.getBlockState(clickedPos);
            if (clickedState.getBlock() instanceof TravelersBackpackBlock) return;

            if (event.getHitVec().getDirection() != Direction.UP
                    || !supportsBackpack(level, clickedPos, clickedState)) return;
            tryPlaceFromCurios(event, player, level);
        } catch (LinkageError ex) {
            LOGGER.warn("[ReForging TB] Skipping Curios right-click placement bridge due to upstream API change", ex);
        }
    }

    private static boolean supportsBackpack(Level level, BlockPos pos, BlockState state) {
        // A hopper rim or chest lid is not a full support face. Recognize these
        // explicitly: item capabilities alone would also match machine ports.
        if (state.getBlock() instanceof HopperBlock
                || state.getBlock() instanceof DispenserBlock
                || state.is(Tags.Blocks.CHESTS) || state.is(Tags.Blocks.BARRELS)) return true;
        if (state.hasBlockEntity()) return level.getBlockEntity(pos) instanceof Hopper;
        return state.isFaceSturdy(level, pos, Direction.UP, SupportType.FULL);
    }

    // The Curios transfer adapter validates incoming stacks, but it has no unequip callback.
    // Ask Curios before taking an entire wearable and recheck the live slot after event callbacks.
    private static boolean canRemove(Player player, ICuriosItemHandler handler, SlotContext ctx, IDynamicStackHandler stacks, ItemStack expected) {
        ItemStack current = stacks.getStackInSlot(ctx.index());
        if (!ItemStack.matches(current, expected) || current.getCount() != 1) return false;
        boolean allowed = (player.isCreative()
                || !EnchantmentHelper.has(current, EnchantmentEffectComponents.PREVENT_ARMOR_CHANGE))
                && CuriosApi.getCurio(current).map(curio -> curio.canUnequip(ctx)).orElse(true);
        var event = new CurioCanUnequipEvent(current, ctx, allowed);
        NeoForge.EVENT_BUS.post(event);
        return event.getUnequipResult().toBoolean(allowed)
                && active(handler, ctx.identifier(), stacks, ctx.index())
                && ItemStack.matches(stacks.getStackInSlot(ctx.index()), expected);
    }

    private static boolean active(ICuriosItemHandler handler, String id, IDynamicStackHandler stacks, int index) {
        // Listeners may disable or replace the target slot during an equip/unequip callback.
        return index >= 0 && index < stacks.getSlots()
                && handler.getStacksHandler(id).map(h -> h.getStacks() == stacks).orElse(false)
                && handler.isSlotActive(id, index);
    }

    private static boolean accepts(ICuriosItemHandler handler, String id, IDynamicStackHandler stacks,
                                   int index, ItemStack candidate) {
        if (!active(handler, id, stacks, index)) return false;
        if (candidate.getCount() != 1 || !stacks.getStackInSlot(index).isEmpty()) return false;
        var adapter = new CuriosResourceHandler(stacks);
        var resource = ItemResource.of(candidate);
        return adapter.getCapacityAsLong(index, resource) >= 1 && adapter.isValid(index, resource)
                && active(handler, id, stacks, index) && stacks.getStackInSlot(index).isEmpty();
    }

    private static void tryPlaceFromCurios(PlayerInteractEvent.RightClickBlock event, Player player, Level level) {
        if (!TravelersBackpackConfig.SERVER.backpackSettings.rightClickUnequip.get()) return;
        Optional<ICuriosItemHandler> optHandler = CuriosApi.getCuriosInventory(player);
        if (optHandler.isEmpty()) return;
        ICuriosItemHandler handler = optHandler.get();

        Optional<SlotResult> found = handler.findFirstCurio(
                stack -> !stack.isEmpty() && stack.getItem() instanceof TravelersBackpackItem);
        if (found.isEmpty()) return;

        SlotResult slotResult = found.get();
        ItemStack worn = slotResult.stack();
        if (worn.isEmpty() || !(worn.getItem() instanceof TravelersBackpackItem)) return;

        SlotContext ctx = slotResult.slotContext();
        Optional<ICurioStacksHandler> optStacksHandler = handler.getStacksHandler(ctx.identifier());
        if (optStacksHandler.isEmpty()) return;
        IDynamicStackHandler stacks = optStacksHandler.get().getStacks();
        int index = ctx.index();
        if (index < 0 || index >= stacks.getSlots()) return;

        ItemStack simulatedExtract = worn.copy();
        if (!handler.isSlotActive(ctx.identifier(), index)
                || !canRemove(player, handler, ctx, stacks, simulatedExtract)) return;

        // Verify target placement permissions, Adventure mode rules, and space before mutating Curios or world.
        UseOnContext previewUseOn = new UseOnContext(level, player, InteractionHand.MAIN_HAND,
                simulatedExtract.copy(), event.getHitVec());
        BlockPlaceContext placeCtx = new BlockPlaceContext(previewUseOn);
        BlockPos targetPos = placeCtx.getClickedPos();
        // Never replace the clicked support itself (including replaceable layers).
        if (!targetPos.equals(event.getPos().above()) || !placeCtx.canPlace()) return;
        if (!level.mayInteract(player, targetPos)
                || !player.mayUseItemAt(targetPos, placeCtx.getClickedFace(), simulatedExtract)) {
            return;
        }
        if (!player.getAbilities().mayBuild) {
            AdventureModePredicate predicate = simulatedExtract.get(DataComponents.CAN_PLACE_ON);
            if (predicate == null || !predicate.test(new BlockInWorld(level, event.getPos(), false))) {
                return;
            }
        }

        if (level.isClientSide()) {
            ItemStack clientCopy = simulatedExtract.copy();
            InteractionResult clientResult = clientCopy.useOn(new UseOnContext(
                    level, player, InteractionHand.MAIN_HAND, clientCopy, event.getHitVec()));
            if (!clientResult.consumesAction()) return;
            player.swing(InteractionHand.MAIN_HAND);
            event.setCanceled(true);
            event.setCancellationResult(clientResult);
            return;
        }

        // Server: capture pre-placement target snapshot, extract authoritatively from Curios, then place via ItemStack.useOn
        // (UseItemOnBlockEvent + CommonHooks.onPlaceItemIntoWorld -> Adventure checks, BlockSnapshots, EntityPlaceEvent + auto-rollback).
        BlockSnapshot preTargetSnapshot = BlockSnapshot.create(level.dimension(), level, targetPos);
        BlockState preTargetState = level.getBlockState(targetPos);

        if (!handler.isSlotActive(ctx.identifier(), index)
                || !canRemove(player, handler, ctx, stacks, simulatedExtract)) return;
        ItemStack extracted = stacks.getStackInSlot(index);
        try {
            stacks.setStackInSlot(index, ItemStack.EMPTY);
        } catch (RuntimeException ex) {
            if (stacks.getStackInSlot(index).isEmpty()) {
                returnExtractedStack(player, stacks, index, extracted, null);
            }
            throw ex;
        }
        if (!stacks.getStackInSlot(index).isEmpty()) return;

        ItemStack placeCopy = extracted.copy();
        InteractionResult result;
        try {
            result = placeCopy.useOn(new UseOnContext(
                    level, player, InteractionHand.MAIN_HAND, placeCopy, event.getHitVec()));
        } catch (RuntimeException ex) {
            reconcileFailedPlacement(player, level, targetPos, preTargetSnapshot, preTargetState,
                    stacks, index, extracted, placeCopy);
            throw ex;
        }

        boolean placed = result.consumesAction()
                && level.getBlockState(targetPos).getBlock() instanceof TravelersBackpackBlock;
        if (!placed) {
            reconcileFailedPlacement(player, level, targetPos, preTargetSnapshot, preTargetState,
                    stacks, index, extracted, placeCopy);
            return;
        }

        if (player.containerMenu instanceof BackpackItemMenu) {
            player.closeContainer();
        }
        player.swing(InteractionHand.MAIN_HAND);
        event.setCanceled(true);
        event.setCancellationResult(result);
    }

    /**
     * Reconciles world state and Curios slot after a rejected or throwing placement so the backpack
     * exists in exactly one place (either rolled back cleanly into Curios with world restored,
     * returned via player inventory if a foreign item occupied the Curios slot in the meantime, or
     * left in the world without duplicating if world rollback was rejected).
     */
    private static void reconcileFailedPlacement(Player player, Level level, BlockPos targetPos,
                                                 BlockSnapshot preTargetSnapshot, BlockState preTargetState,
                                                 IDynamicStackHandler stacks, int index,
                                                 ItemStack extracted, ItemStack placeCopy) {
        level.captureBlockSnapshots = false;
        if (!level.capturedBlockSnapshots.isEmpty()) {
            List<BlockSnapshot> snapshots = List.copyOf(level.capturedBlockSnapshots);
            level.capturedBlockSnapshots.clear();
            level.restoringBlockSnapshots = true;
            try {
                for (int i = snapshots.size() - 1; i >= 0; i--) {
                    snapshots.get(i).restore(Block.UPDATE_ALL);
                }
            } finally {
                level.restoringBlockSnapshots = false;
            }
        }
        if (level.getBlockState(targetPos).getBlock() instanceof TravelersBackpackBlock) {
            level.restoringBlockSnapshots = true;
            try {
                if (!preTargetSnapshot.restoreToLocation(level, targetPos, Block.UPDATE_ALL)) {
                    level.setBlockAndUpdate(targetPos, preTargetState);
                }
            } finally {
                level.restoringBlockSnapshots = false;
            }
        }
        if (!(level.getBlockState(targetPos).getBlock() instanceof TravelersBackpackBlock)) {
            returnExtractedStack(player, stacks, index, extracted, placeCopy);
        } else {
            LOGGER.error("[ReForging TB] Failed placement left backpack block at {}; skipping Curios restore to prevent duplication",
                    targetPos);
        }
    }

    private static void returnExtractedStack(Player player, IDynamicStackHandler stacks, int index,
                                             ItemStack extracted, ItemStack placeCopy) {
        ItemStack slotNow = stacks.getStackInSlot(index);
        if (slotNow.isEmpty()) {
            stacks.setStackInSlot(index, extracted);
            ItemStack after = stacks.getStackInSlot(index);
            if (after == extracted
                    || (!after.isEmpty()
                    && ItemStack.isSameItemSameComponents(after, extracted)
                    && after.getCount() >= extracted.getCount())) {
                return;
            }
            // Slot refused our stack (remained empty or holds another item); return extracted safely to the player.
            player.getInventory().placeItemBackInInventory(extracted);
            return;
        }
        if (slotNow == extracted || (placeCopy != null && slotNow == placeCopy)) {
            // Exact same transferred stack instance is already back in the Curios slot; avoid duplicating it.
            return;
        }
        // Slot now holds a distinct stack (even if component-identical); keep it untouched and return extracted safely.
        player.getInventory().placeItemBackInInventory(extracted);
    }

    private static void tryEquipIntoCurios(PlayerInteractEvent.RightClickBlock event, Player player, Level level,
                                           BlockPos pos, BlockState state, BackpackBlockEntity blockEntity) {
        if (!TravelersBackpackConfig.SERVER.backpackSettings.rightClickEquip.get()) return;
        if (AttachmentUtils.isWearingBackpack(player)) return;

        Optional<ICuriosItemHandler> optHandler = CuriosApi.getCuriosInventory(player);
        if (optHandler.isEmpty()) return;
        ICuriosItemHandler handler = optHandler.get();

        Block block = state.getBlock();
        ItemStack backpackStack = blockEntity.toItemStack(new ItemStack(block));
        if (backpackStack.isEmpty()) return;

        EmptyCurioSlot targetSlot = findEmptyValidSlot(handler, backpackStack);
        if (targetSlot == null) return;

        if (!level.isClientSide()) {
            if (!transferPlacedBackpackToSlot(player, level, pos, state, blockEntity,
                    handler, targetSlot, backpackStack)) {
                event.setCanceled(true);
                event.setCancellationResult(InteractionResult.FAIL);
                return;
            }
        }
        player.swing(InteractionHand.MAIN_HAND);
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
    }

    /**
     * Atomically transfers a placed backpack block into the target Curios slot, capturing a full
     * BlockSnapshot (including BackpackBlockEntity NBT and isSleepingBagDeployed) before removal
     * and reconciling both the Curios slot and world block on rejection or exception.
     */
    static boolean transferPlacedBackpackToSlot(Player player, Level level, BlockPos pos, BlockState state,
                                                BackpackBlockEntity blockEntity, ICuriosItemHandler handler,
                                                EmptyCurioSlot target, ItemStack backpackStack) {
        IDynamicStackHandler stacks = target.stacks;
        int slotIndex = target.index;
        if (!active(handler, target.id, stacks, slotIndex)
                || level.getBlockEntity(pos) != blockEntity || !level.getBlockState(pos).equals(state)
                || hasPlayersUsing(blockEntity.getWrapper())
                || !ItemStack.matches(blockEntity.toItemStack(new ItemStack(state.getBlock())), backpackStack)) return false;
        Direction facing = state.hasProperty(TravelersBackpackBlock.FACING)
                ? state.getValue(TravelersBackpackBlock.FACING)
                : blockEntity.getBlockDirection();
        boolean wasSleepingBagDeployed = blockEntity.isSleepingBagDeployed();
        BlockSnapshot preBreakSnapshot = BlockSnapshot.create(level.dimension(), level, pos);
        ItemStack rollbackStack = backpackStack.copy();

        if (!level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState())) {
            return false;
        }

        // Verify the target Curios slot is still empty after block removal (e.g., if a block-change listener occupied it).
        if (!active(handler, target.id, stacks, slotIndex) || !stacks.getStackInSlot(slotIndex).isEmpty()) {
            reconcileFailedPickup(player, level, pos, preBreakSnapshot, state, rollbackStack,
                    wasSleepingBagDeployed, stacks, slotIndex, null);
            return false;
        }

        ItemStack insertCandidate = backpackStack.copy();
        boolean accepted;
        try {
            accepted = accepts(handler, target.id, stacks, slotIndex, insertCandidate);
            if (accepted) stacks.setStackInSlot(slotIndex, insertCandidate);
        } catch (RuntimeException ex) {
            reconcileFailedPickup(player, level, pos, preBreakSnapshot, state, rollbackStack,
                    wasSleepingBagDeployed, stacks, slotIndex, insertCandidate);
            throw ex;
        }

        if (!accepted || !ItemStack.matches(stacks.getStackInSlot(slotIndex), insertCandidate)) {
            reconcileFailedPickup(player, level, pos, preBreakSnapshot, state, rollbackStack,
                    wasSleepingBagDeployed, stacks, slotIndex, insertCandidate);
            return false;
        }

        blockEntity.removeSleepingBag(level, facing);
        level.playSound(null, player.blockPosition(), SoundEvents.ARMOR_EQUIP_LEATHER.value(),
                SoundSource.PLAYERS, 1.0F,
                (level.getRandom().nextFloat() - level.getRandom().nextFloat()) * 0.2F + 1.0F);
        return true;
    }

    private static void reconcileFailedPickup(Player player, Level level, BlockPos pos,
                                              BlockSnapshot preBreakSnapshot, BlockState state,
                                              ItemStack rollbackStack, boolean wasSleepingBagDeployed,
                                              IDynamicStackHandler stacks, int slotIndex,
                                              ItemStack insertCandidate) {
        // Only clear the Curios slot if our own slot update actually wrote insertCandidate into it
        // (verified by reference identity so an independent, even component-identical stack is never deleted).
        if (insertCandidate != null) {
            ItemStack slotNow = stacks.getStackInSlot(slotIndex);
            if (!slotNow.isEmpty() && slotNow == insertCandidate) {
                stacks.setStackInSlot(slotIndex, ItemStack.EMPTY);
                ItemStack afterClear = stacks.getStackInSlot(slotIndex);
                if (afterClear == insertCandidate) {
                    LOGGER.error("[ReForging TB] Curios slot {} still holds transferred backpack after pickup failure at {}; skipping world restore to prevent duplication",
                            slotIndex, pos);
                    return;
                }
            }
        }

        boolean restored = restorePlacedBackpack(level, pos, preBreakSnapshot, state, rollbackStack, wasSleepingBagDeployed);
        if (!restored) {
            LOGGER.error("[ReForging TB] Failed to restore backpack block at {}; returning stack to player inventory to prevent item loss", pos);
            player.getInventory().placeItemBackInInventory(rollbackStack);
        }
    }

    private static boolean restorePlacedBackpack(Level level, BlockPos pos, BlockSnapshot preBreakSnapshot,
                                                 BlockState state, ItemStack stack, boolean wasSleepingBagDeployed) {
        level.restoringBlockSnapshots = true;
        try {
            boolean snapOk = preBreakSnapshot.restoreToLocation(level, pos, Block.UPDATE_ALL);
            if (snapOk
                    && level.getBlockState(pos).getBlock() instanceof TravelersBackpackBlock
                    && level.getBlockEntity(pos) instanceof BackpackBlockEntity restoredBe) {
                if (restoredBe.isSleepingBagDeployed() != wasSleepingBagDeployed) {
                    restoredBe.setSleepingBagDeployed(wasSleepingBagDeployed);
                }
                return true;
            }
            if (level.setBlockAndUpdate(pos, state)
                    && level.getBlockEntity(pos) instanceof BackpackBlockEntity restoredBe) {
                restoredBe.setBackpack(stack);
                restoredBe.setSleepingBagDeployed(wasSleepingBagDeployed);
                return true;
            }
            return false;
        } finally {
            level.restoringBlockSnapshots = false;
        }
    }

    private record EmptyCurioSlot(String id, IDynamicStackHandler stacks, int index) {}

    private static EmptyCurioSlot findEmptyValidSlot(ICuriosItemHandler handler, ItemStack stack) {
        // Prefer Curios' "back" slot first.
        Optional<ICurioStacksHandler> back = handler.getStacksHandler("back");
        if (back.isPresent()) {
            EmptyCurioSlot found = findInHandler(handler, back.get(), stack);
            if (found != null) return found;
        }
        for (Map.Entry<String, ICurioStacksHandler> entry : handler.getCurios().entrySet()) {
            if ("back".equals(entry.getKey())) continue;
            EmptyCurioSlot found = findInHandler(handler, entry.getValue(), stack);
            if (found != null) return found;
        }
        return null;
    }

    private static EmptyCurioSlot findInHandler(ICuriosItemHandler handler, ICurioStacksHandler slots, ItemStack stack) {
        IDynamicStackHandler stacks = slots.getStacks();
        String id = slots.getIdentifier();
        for (int i = 0; i < stacks.getSlots(); i++) {
            if (accepts(handler, id, stacks, i, stack)) {
                return new EmptyCurioSlot(id, stacks, i);
            }
        }
        return null;
    }

    /**
     * Checks whether any player currently has the backpack open without hard-binding to
     * BackpackWrapper.getPlayersUsing()'s concrete return type (ArrayList in 11.2.9 vs
     * LinkedHashSet in 11.2.10+). Fails closed (returns true) on reflection/type errors so
     * we never take over a backpack whose active viewer state cannot be verified.
     */
    private static boolean hasPlayersUsing(BackpackWrapper wrapper) {
        if (wrapper == null) return true;
        Method method = cachedGetPlayersUsing;
        if (!getPlayersUsingResolved) {
            try {
                method = wrapper.getClass().getMethod("getPlayersUsing");
            } catch (NoSuchMethodException ignored) {
                method = null;
            }
            cachedGetPlayersUsing = method;
            getPlayersUsingResolved = true;
        }
        if (method == null) return true;
        try {
            Object users = method.invoke(wrapper);
            if (users instanceof Collection<?> col) {
                return !col.isEmpty();
            }
            return true;
        } catch (ReflectiveOperationException ignored) {
            return true;
        }
    }
}
