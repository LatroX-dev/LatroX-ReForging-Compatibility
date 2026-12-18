package net.latrox.reforging.harvestband;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import net.latrox.reforging.harvestband.PlantClassifier.BandMode;
import net.latrox.reforging.harvestband.PlantClassifier.PlantKind;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.HoeItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.AttachedStemBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.BonemealableBlock;
import net.minecraft.world.level.block.CaveVines;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.StemBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.CommonHooks;
import net.neoforged.neoforge.common.ItemAbilities;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Runtime compatibility engine extending Forsaken Relics' Harvest Goddess Band to
 * cleanly harvest and grow modded crops, right-click-harvestable plants, fruit leaves,
 * trellises, vines, mushroom colonies, and ore canes while preserving block entities,
 * crop traits, blockstate properties, Quality Food bonuses, and mod balance rules.
 */
public final class HarvestBandCompat {
    private static final Logger LOGGER = LoggerFactory.getLogger("ReForgingHarvestBand");
    private static final int MAX_CANE_SCAN_HEIGHT = 16;
    public static final int UNHANDLED = Integer.MIN_VALUE;
    public static final int HANDLED_NO_GROWTH = -1;

    private HarvestBandCompat() {}

    public static int runTick(
            Object bandItem,
            Map<UUID, Integer> lastTick,
            ServerPlayer player,
            ItemStack stack,
            boolean now
    ) {
        if (bandItem == null || player == null || stack == null || lastTick == null) {
            return UNHANDLED;
        }
        if (!ForsakenBridge.ensureReady(bandItem.getClass().getClassLoader())) {
            return UNHANDLED;
        }
        if (player.isSpectator()) {
            return HANDLED_NO_GROWTH;
        }

        Object harvest = ForsakenBridge.ability(bandItem, player, stack, "harvest");
        if (harvest == null) {
            return UNHANDLED;
        }
        if (!ForsakenBridge.usable(harvest)) {
            return HANDLED_NO_GROWTH;
        }

        int interval = Math.max(10, (int) Math.round(ForsakenBridge.stat(harvest, "interval") * 20.0));
        if (!now && player.tickCount % Math.max(20, interval) != 0) {
            return HANDLED_NO_GROWTH;
        }
        Integer previous = lastTick.put(player.getUUID(), player.tickCount);
        if (previous != null && previous == player.tickCount) {
            return HANDLED_NO_GROWTH;
        }

        BandMode mode = BandMode.of(ForsakenBridge.mode(harvest));
        int radius = (int) Math.round(ForsakenBridge.stat(harvest, "radius"));
        ServerLevel level = player.level();

        HarvestCounts counts = new HarvestCounts();

        if (mode != BandMode.GATHER) {
            boolean replant = ForsakenBridge.rank(harvest, "replant");
            double bonus = ForsakenBridge.rank(harvest, "bounty")
                    ? ForsakenBridge.stat(harvest, "bounty")
                    : 0.0;
            int yMax = mode == BandMode.EVERYTHING ? 5 : 3;
            Set<BlockPos> visited = new HashSet<>();

            BlockPos center = player.blockPosition();
            for (BlockPos pos : BlockPos.betweenClosed(
                    center.offset(-radius, -3, -radius),
                    center.offset(radius, yMax, radius))) {
                BlockPos at = pos.immutable();
                if (visited.contains(at)) {
                    continue;
                }
                BlockState state = level.getBlockState(at);
                if (state.isAir()) {
                    continue;
                }
                processHarvestCandidate(level, player, at, state, mode, replant, bonus, visited, counts);
            }
        }

        int gathered = 0;
        if (mode == BandMode.GATHER || ForsakenBridge.rank(harvest, "magnet")) {
            for (ItemEntity item : level.getEntitiesOfClass(
                    ItemEntity.class, player.getBoundingBox().inflate(radius))) {
                if (!item.isAlive() || item.hasPickUpDelay()) {
                    continue;
                }
                item.setNoPickUpDelay();
                item.playerTouch(player);
                gathered++;
            }
        }

        if (counts.reaped > 0 || gathered > 0) {
            Object expAbility = ForsakenBridge.ability(bandItem, player, stack, "harvest");
            if (expAbility != null) {
                ForsakenBridge.experience(expAbility, "reap", counts.reaped + gathered * 0.1);
            }
            if (counts.bountiful > 0) {
                Object bountyAbility = ForsakenBridge.ability(bandItem, player, stack, "harvest");
                if (bountyAbility != null) {
                    ForsakenBridge.experience(bountyAbility, "bounty", counts.bountiful);
                }
            }
            Object statsAbility = ForsakenBridge.ability(bandItem, player, stack, "harvest");
            if (statsAbility != null) {
                if (counts.reaped > 0) {
                    ForsakenBridge.metric(statsAbility, "reaped", counts.reaped);
                }
                if (counts.replanted > 0) {
                    ForsakenBridge.metric(statsAbility, "replanted", counts.replanted);
                }
            }
            level.playSound(
                    null,
                    player.getX(),
                    player.getY(),
                    player.getZ(),
                    SoundEvents.CROP_BREAK,
                    SoundSource.PLAYERS,
                    0.5f,
                    1.1f + player.getRandom().nextFloat() * 0.2f
            );
            level.sendParticles(
                    ParticleTypes.HAPPY_VILLAGER,
                    player.getX(),
                    player.getY() + 1.0,
                    player.getZ(),
                    Math.min(8, 2 + counts.reaped),
                    0.6,
                    0.6,
                    0.6,
                    0.0
            );
        }

        return Math.max(0, radius);
    }

    public static boolean runGrowth(Object bandItem, ServerPlayer player, ItemStack stack, int radius) {
        if (bandItem == null || player == null || stack == null) {
            return false;
        }
        if (!ForsakenBridge.ensureReady(bandItem.getClass().getClassLoader())) {
            return false;
        }

        Object ability = ForsakenBridge.ability(bandItem, player, stack, "verdant_growth");
        if (ability == null) {
            return false;
        }
        if (!ForsakenBridge.usable(ability)) {
            return true;
        }

        double chance = ForsakenBridge.stat(ability, "chance");
        int budget = (int) Math.round(ForsakenBridge.stat(ability, "plants"));
        ServerLevel level = player.level();
        int grown = 0;

        BlockPos center = player.blockPosition();
        for (BlockPos pos : BlockPos.betweenClosed(
                center.offset(-radius, -3, -radius),
                center.offset(radius, 5, radius))) {
            if (grown >= budget) {
                break;
            }
            BlockState state = level.getBlockState(pos);
            if (state.isAir()) {
                continue;
            }
            Block block = state.getBlock();
            if (!(block instanceof BonemealableBlock plant) || !PlantClassifier.isGrowthTarget(state)) {
                continue;
            }
            if (state.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)
                    && state.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.UPPER) {
                continue;
            }
            PlantKind kind = PlantClassifier.classify(block);
            if (kind == PlantKind.SUSHI_AVOCADO_LEAF) {
                IntegerProperty stage = PlantClassifier.findIntProperty(state, "stage");
                if (stage == null || state.getValue(stage) != 1) {
                    continue;
                }
            }
            if (!player.mayInteract(level, pos)) {
                continue;
            }

            if (block instanceof StemBlock && !plant.isValidBonemealTarget(level, pos, state)) {
                if (player.getRandom().nextDouble() >= chance) {
                    continue;
                }
                BlockPos at = pos.immutable();
                for (int tries = 0; tries < 40 && level.getBlockState(at) == state; tries++) {
                    state.randomTick(level, at, level.getRandom());
                }
                if (level.getBlockState(at) == state) {
                    continue;
                }
                emitGrowthParticles(level, at);
                grown++;
                continue;
            }

            if (!plant.isValidBonemealTarget(level, pos, state)) {
                continue;
            }

            // Respect mod-defined bonemeal rules (e.g. Mystical Agriculture returns false here).
            if (block instanceof CropBlock && !plant.isBonemealSuccess(level, level.getRandom(), pos, state)) {
                continue;
            }
            if (player.getRandom().nextDouble() >= chance) {
                continue;
            }

            BlockPos at = pos.immutable();
            boolean progressed = false;

            if (PlantClassifier.isProductiveFarmingCrop(kind)) {
                plant.performBonemeal(level, level.getRandom(), at, state);
                progressed = !level.getBlockState(at).equals(state);
            } else if (block instanceof CropBlock crop) {
                if (!CommonHooks.canCropGrow(level, at, state, true)) {
                    continue;
                }
                int currentAge = crop.getAge(state);
                int nextAge = Math.min(crop.getMaxAge(), currentAge + 1);
                if (nextAge <= currentAge) {
                    continue;
                }
                BlockState nextState = advanceCropPreservingProperties(state, crop, nextAge);
                if (!nextState.equals(state)) {
                    level.setBlock(at, nextState, 2);
                    CommonHooks.fireCropGrowPost(level, at, state);
                    progressed = true;
                }
            } else {
                if (!plant.isBonemealSuccess(level, level.getRandom(), at, state)) {
                    continue;
                }
                BlockState aboveBefore = level.getBlockState(at.above());
                BlockState belowBefore = level.getBlockState(at.below());
                plant.performBonemeal(level, level.getRandom(), at, state);
                progressed = !level.getBlockState(at).equals(state)
                        || !level.getBlockState(at.above()).equals(aboveBefore)
                        || !level.getBlockState(at.below()).equals(belowBefore);
            }

            if (progressed) {
                emitGrowthParticles(level, at);
                grown++;
            }
        }

        if (grown == 0) {
            return true;
        }
        Object expAbility = ForsakenBridge.ability(bandItem, player, stack, "verdant_growth");
        if (expAbility != null) {
            ForsakenBridge.experience(expAbility, "grow", grown * 0.5);
        }
        Object statAbility = ForsakenBridge.ability(bandItem, player, stack, "verdant_growth");
        if (statAbility != null) {
            ForsakenBridge.metric(statAbility, "grown", grown);
        }
        return true;
    }

    private static void processHarvestCandidate(
            ServerLevel level,
            ServerPlayer player,
            BlockPos initialPos,
            BlockState initialState,
            BandMode mode,
            boolean replant,
            double bonus,
            Set<BlockPos> visited,
            HarvestCounts counts
    ) {
        Block block = initialState.getBlock();
        PlantKind kind = PlantClassifier.classify(block);

        // Tag-based & gourd checks for unclassified blocks.
        if (kind == PlantKind.DEFAULT) {
            if (initialState.is(PlantClassifier.CROPARIUM_CROPS_TAG)) {
                if (PlantClassifier.isAtMaxIntProperty(initialState, PlantClassifier.findAgeProperty(initialState))) {
                    visited.add(initialPos);
                    harvestCropariumCrop(level, player, initialPos, initialState, bonus, counts);
                }
                return;
            }
            if (isGrownGourd(level, initialPos, initialState)) {
                visited.add(initialPos);
                harvestWholeBreak(level, player, initialPos, initialState, bonus, counts);
                return;
            }
            if (mode == BandMode.EVERYTHING && initialState.is(BlockTags.CROPS)) {
                if (PlantClassifier.isAtMaxIntProperty(initialState, PlantClassifier.findAgeProperty(initialState))) {
                    visited.add(initialPos);
                    harvestBreakAndReplant(level, player, initialPos, initialState, replant, bonus, false, counts);
                }
            }
            return;
        }

        if (!PlantClassifier.isAllowedInMode(kind, mode)) {
            return;
        }

        BlockPos at = initialPos;
        BlockState state = initialState;

        if (kind.redirectUpperToLower
                && state.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)
                && state.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.UPPER) {
            BlockPos lower = at.below();
            BlockState lowerState = level.getBlockState(lower);
            if (lowerState.getBlock() != block) {
                visited.add(at);
                return;
            }
            visited.add(at);
            at = lower;
            state = lowerState;
            if (visited.contains(at)) {
                return;
            }
        }

        if (kind == PlantKind.TALL_CANE || kind == PlantKind.GROWABLE_ORE_CANE) {
            if (level.getBlockState(at.below()).is(block)) {
                harvestCaneColumnTopDown(level, player, at, block, bonus, visited, counts);
            }
            return;
        }

        if (!isRipe(level, at, state, kind)) {
            return;
        }

        visited.add(at);

        switch (kind) {
            case PF_FIELD_CROP, PF_DOUBLE_CROP, PF_EVERYTHING -> {
                if (kind == PlantKind.PF_DOUBLE_CROP) {
                    visited.add(at.above());
                }
                harvestProductiveFarming(level, player, at, state, kind, bonus, counts);
            }
            case CROPARIUM_MARINE, BAKERIES_REAP, XP_BERRY_BUSH, FD_TOMATO,
                 PT_FRUIT_LEAF, RU_APPLE_LEAF, RU_DUSKMELON, SWEET_BERRY_BUSH,
                 CAVE_VINES, YCB_PRICKLY_PEACH, HEXTALE_CRYSTAL_CANE -> {
                harvestViaUseWithoutItem(level, player, at, state, kind, bonus, ItemStack.EMPTY, counts);
            }
            case FF_FRUIT_LEAF, FF_HANGING_FRUIT -> {
                ItemStack directFruit = ModBridge.resolveFruitfulFunFruit(state);
                harvestViaUseWithoutItem(level, player, at, state, kind, bonus, directFruit, counts);
            }
            case SUSHI_AVOCADO_LEAF -> {
                ItemStack avocado = ModBridge.resolveSushiAvocado();
                harvestViaUseItemOnEmpty(level, player, at, state, kind, bonus, avocado, counts);
            }
            case FOT_POMEGRANATE, FOT_TALL_POMEGRANATE -> {
                if (kind == PlantKind.FOT_TALL_POMEGRANATE) {
                    visited.add(at.above());
                }
                harvestFishOfThievesPomegranate(level, player, at, state, bonus, counts);
            }
            case FD_MUSHROOM_COLONY -> harvestMushroomColony(level, player, at, state, bonus, counts);
            case CROPTOPIA_FIELD, CROPTOPIA_LEAF ->
                    harvestInPlaceWithRelicDrops(level, player, at, state, 0, bonus, counts);
            case FD_RICE_PANICLES, OCCULTISM_REPLANTABLE -> {
                if (replant) {
                    harvestInPlaceWithRelicDrops(level, player, at, state, 0, bonus, counts);
                } else {
                    harvestWholeBreak(level, player, at, state, bonus, counts);
                }
            }
            case FOT_PINEAPPLE, VANILLA_PITCHER -> {
                visited.add(at.above());
                harvestWholeBreak(level, player, at, state, bonus, counts);
            }
            case FOT_TREE_FRUIT, FOT_BANANA -> harvestWholeBreak(level, player, at, state, bonus, counts);
            case GENERIC_FIELD_CROP -> {
                if (replant && PlantClassifier.hasCustomUseWithoutItem(block.getClass())) {
                    if (harvestViaUseWithoutItem(level, player, at, state, kind, bonus, ItemStack.EMPTY, counts)) {
                        return;
                    }
                    // If the block state did not change, fall through to standard crop harvesting.
                    state = level.getBlockState(at);
                    if (!isRipe(level, at, state, kind)) {
                        return;
                    }
                }
                harvestBreakAndReplant(level, player, at, state, replant, bonus, true, counts);
            }
            case GENERIC_EVERYTHING_CROP ->
                    harvestBreakAndReplant(level, player, at, state, replant, bonus, false, counts);
            default -> {}
        }
    }

    private static boolean isRipe(ServerLevel level, BlockPos pos, BlockState state, PlantKind kind) {
        Block block = state.getBlock();
        return switch (kind) {
            case PF_FIELD_CROP, PF_DOUBLE_CROP, PF_EVERYTHING, CROPTOPIA_FIELD,
                 FD_TOMATO, FD_RICE_PANICLES, BAKERIES_REAP, XP_BERRY_BUSH,
                 OCCULTISM_REPLANTABLE, GENERIC_FIELD_CROP ->
                    block instanceof CropBlock crop && crop.isMaxAge(state);
            case CROPTOPIA_LEAF ->
                    block instanceof CropBlock crop
                            && crop.isMaxAge(state)
                            && !PlantClassifier.isBoolTrue(state, "persistent");
            case CROPARIUM_MARINE, FD_MUSHROOM_COLONY, RU_APPLE_LEAF, RU_DUSKMELON,
                 FOT_POMEGRANATE, FOT_TALL_POMEGRANATE, FOT_PINEAPPLE, FOT_TREE_FRUIT,
                 VANILLA_PITCHER, GENERIC_EVERYTHING_CROP ->
                    PlantClassifier.isAtMaxIntProperty(state, PlantClassifier.findAgeProperty(state));
            case SWEET_BERRY_BUSH ->
                    PlantClassifier.isAtMaxIntProperty(state, PlantClassifier.findAgeProperty(state));
            case PT_FRUIT_LEAF -> ModBridge.isProductiveTreesFruitRipe(state);
            case FF_FRUIT_LEAF -> ModBridge.isFruitfulFunLeafRipe(level, pos, state);
            case FF_HANGING_FRUIT -> true;
            case SUSHI_AVOCADO_LEAF -> {
                IntegerProperty stage = PlantClassifier.findIntProperty(state, "stage");
                yield stage != null && state.getValue(stage) >= 2;
            }
            case CAVE_VINES -> CaveVines.hasGlowBerries(state);
            case YCB_PRICKLY_PEACH -> PlantClassifier.isBoolTrue(state, "fruit");
            case HEXTALE_CRYSTAL_CANE -> PlantClassifier.isBoolTrue(state, "podded");
            case FOT_BANANA -> !state.isRandomlyTicking();
            default -> false;
        };
    }

    private static boolean canHarvestBlock(ServerLevel level, ServerPlayer player, BlockPos at, BlockState state) {
        if (!player.mayInteract(level, at)) {
            return false;
        }
        return !CommonHooks.fireBlockBreak(
                level,
                player.gameMode.getGameModeForPlayer(),
                player,
                at,
                state
        ).isCanceled();
    }

    private static void harvestProductiveFarming(
            ServerLevel level,
            ServerPlayer player,
            BlockPos at,
            BlockState state,
            PlantKind kind,
            double bonus,
            HarvestCounts counts
    ) {
        if (level.getBlockEntity(at) != null) {
            if (harvestViaUseWithoutItem(level, player, at, state, kind, bonus, ItemStack.EMPTY, counts)) {
                return;
            }
        }
        // Fallback if a Productive Farming crop somehow lacks its CropBlockEntity.
        int harvestedAge = ModBridge.productiveFarmingHarvestedAge(state.getBlock());
        harvestInPlaceWithRelicDrops(level, player, at, state, harvestedAge, bonus, counts);
        ModBridge.productiveFarmingPostHarvest(state, level, at, player);
    }

    private static void harvestCropariumCrop(
            ServerLevel level,
            ServerPlayer player,
            BlockPos at,
            BlockState state,
            double bonus,
            HarvestCounts counts
    ) {
        if (!canHarvestBlock(level, player, at, state)) {
            return;
        }
        Set<UUID> before = snapshotItemUuids(level, at);
        boolean qfPushed = QualityFoodBridge.push(level, at, state, player);
        try {
            if (!ModBridge.invokeCropariumHarvest(level, at, state, player)) {
                return;
            }
            BlockState after = level.getBlockState(at);
            if (after.equals(state)) {
                return;
            }
            applyInPlaceBounty(level, player, at, before, ItemStack.EMPTY, bonus, counts);
            level.levelEvent(2001, at, Block.getId(state));
            counts.reaped++;
            if (!after.isAir()) {
                counts.replanted++;
            }
        } finally {
            QualityFoodBridge.pop(qfPushed);
        }
    }

    private static void harvestFishOfThievesPomegranate(
            ServerLevel level,
            ServerPlayer player,
            BlockPos at,
            BlockState state,
            double bonus,
            HarvestCounts counts
    ) {
        if (!canHarvestBlock(level, player, at, state)) {
            return;
        }
        Set<UUID> before = snapshotItemUuids(level, at);
        boolean qfPushed = QualityFoodBridge.push(level, at, state, player);
        try {
            if (!ModBridge.invokeFishOfThievesPick(state, level, at, player)) {
                return;
            }
            BlockState after = level.getBlockState(at);
            if (after.equals(state)) {
                return;
            }
            applyInPlaceBounty(level, player, at, before, ItemStack.EMPTY, bonus, counts);
            level.levelEvent(2001, at, Block.getId(state));
            counts.reaped++;
            if (!after.isAir()) {
                counts.replanted++;
            }
        } finally {
            QualityFoodBridge.pop(qfPushed);
        }
    }

    private static void harvestMushroomColony(
            ServerLevel level,
            ServerPlayer player,
            BlockPos at,
            BlockState state,
            double bonus,
            HarvestCounts counts
    ) {
        IntegerProperty ageProp = PlantClassifier.findAgeProperty(state);
        if (ageProp == null) {
            return;
        }
        int yieldCount = state.getValue(ageProp);
        if (yieldCount <= 0 || !canHarvestBlock(level, player, at, state)) {
            return;
        }
        ItemStack mushroom = state.getCloneItemStack(level, at, false);
        if (mushroom.isEmpty()) {
            return;
        }
        boolean qfPushed = QualityFoodBridge.push(level, at, state, player);
        try {
            BlockState reset = PlantClassifier.resetAgePreservingProperties(state, ageProp, 0);
            level.setBlock(at, reset, 3);
            ItemStack drop = mushroom.copyWithCount(yieldCount);
            Block.popResource(level, at, drop);
            if (bonus > 0.0 && player.getRandom().nextDouble() < bonus) {
                Block.popResource(level, at, drop.copy());
                counts.bountiful++;
            }
            level.levelEvent(2001, at, Block.getId(state));
            counts.reaped++;
            counts.replanted++;
        } finally {
            QualityFoodBridge.pop(qfPushed);
        }
    }

    private static boolean harvestViaUseWithoutItem(
            ServerLevel level,
            ServerPlayer player,
            BlockPos at,
            BlockState state,
            PlantKind kind,
            double bonus,
            ItemStack directFruitFallback,
            HarvestCounts counts
    ) {
        if (!canHarvestBlock(level, player, at, state)) {
            return false;
        }
        Direction face = chooseHarvestFace(level, at, kind);
        BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(at), face, at, false);
        Set<UUID> before = snapshotItemUuids(level, at);
        boolean qfPushed = QualityFoodBridge.push(level, at, state, player);
        try {
            state.useWithoutItem(level, player, hit);
            BlockState after = level.getBlockState(at);
            if (after.equals(state)) {
                return false;
            }
            applyInPlaceBounty(level, player, at, before, directFruitFallback, bonus, counts);
            level.levelEvent(2001, at, Block.getId(state));
            counts.reaped++;
            if (!after.isAir()) {
                counts.replanted++;
            }
            return true;
        } catch (Throwable t) {
            LOGGER.debug("Harvest Goddess Band right-click harvest failed at {} for {}", at, state, t);
            return false;
        } finally {
            QualityFoodBridge.pop(qfPushed);
        }
    }

    private static boolean harvestViaUseItemOnEmpty(
            ServerLevel level,
            ServerPlayer player,
            BlockPos at,
            BlockState state,
            PlantKind kind,
            double bonus,
            ItemStack directFruitFallback,
            HarvestCounts counts
    ) {
        if (!canHarvestBlock(level, player, at, state)) {
            return false;
        }
        Direction face = chooseHarvestFace(level, at, kind);
        BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(at), face, at, false);
        Set<UUID> before = snapshotItemUuids(level, at);
        boolean qfPushed = QualityFoodBridge.push(level, at, state, player);
        try {
            state.useItemOn(ItemStack.EMPTY, level, player, InteractionHand.MAIN_HAND, hit);
            BlockState after = level.getBlockState(at);
            if (after.equals(state)) {
                return false;
            }
            applyInPlaceBounty(level, player, at, before, directFruitFallback, bonus, counts);
            level.levelEvent(2001, at, Block.getId(state));
            counts.reaped++;
            if (!after.isAir()) {
                counts.replanted++;
            }
            return true;
        } catch (Throwable t) {
            LOGGER.debug("Harvest Goddess Band empty-hand useItemOn harvest failed at {} for {}", at, state, t);
            return false;
        } finally {
            QualityFoodBridge.pop(qfPushed);
        }
    }

    private static void harvestInPlaceWithRelicDrops(
            ServerLevel level,
            ServerPlayer player,
            BlockPos at,
            BlockState state,
            int resetAge,
            double bonus,
            HarvestCounts counts
    ) {
        if (!canHarvestBlock(level, player, at, state)) {
            return;
        }
        boolean qfPushed = QualityFoodBridge.push(level, at, state, player);
        try {
            BlockEntity be = level.getBlockEntity(at);
            RolledDrops rolled = ForsakenBridge.rollDrops(level, at, state, be, player, reapingTool(player));
            if (rolled == null) {
                return;
            }
            List<ItemStack> drops = new ArrayList<>(rolled.items);
            if (rolled.experience > 0) {
                state.getBlock().popExperience(level, at, rolled.experience);
            }
            if (bonus > 0.0 && !drops.isEmpty() && player.getRandom().nextDouble() < bonus) {
                for (ItemStack drop : new ArrayList<>(drops)) {
                    drops.add(drop.copy());
                }
                counts.bountiful++;
            }
            IntegerProperty ageProp = PlantClassifier.findAgeProperty(state);
            BlockState reset = ageProp != null
                    ? PlantClassifier.resetAgePreservingProperties(state, ageProp, resetAge)
                    : PlantClassifier.seedlingPreservingProperties(state);
            level.setBlock(at, reset, 3);
            for (ItemStack drop : drops) {
                if (!drop.isEmpty()) {
                    Block.popResource(level, at, drop);
                }
            }
            level.levelEvent(2001, at, Block.getId(state));
            counts.reaped++;
            counts.replanted++;
        } finally {
            QualityFoodBridge.pop(qfPushed);
        }
    }

    private static void harvestBreakAndReplant(
            ServerLevel level,
            ServerPlayer player,
            BlockPos at,
            BlockState state,
            boolean replant,
            double bonus,
            boolean preserveExternalTraits,
            HarvestCounts counts
    ) {
        if (!canHarvestBlock(level, player, at, state)) {
            return;
        }
        boolean qfPushed = QualityFoodBridge.push(level, at, state, player);
        try {
            BlockEntity be = level.getBlockEntity(at);
            RolledDrops rolled = ForsakenBridge.rollDrops(level, at, state, be, player, reapingTool(player));
            if (rolled == null) {
                return;
            }
            List<ItemStack> drops = new ArrayList<>(rolled.items);
            if (rolled.experience > 0) {
                state.getBlock().popExperience(level, at, rolled.experience);
            }

            // Take the replant seed before applying bounty so fixed 1-seed crops (e.g. Mystical Agriculture)
            // double their essence yield without duplicating high-tier seeds.
            ItemStack seed = replant ? takeSeed(drops, level, at, state) : ItemStack.EMPTY;

            if (bonus > 0.0 && player.getRandom().nextDouble() < bonus) {
                if (!drops.isEmpty()) {
                    for (ItemStack drop : new ArrayList<>(drops)) {
                        drops.add(drop.copy());
                    }
                    counts.bountiful++;
                } else if (!seed.isEmpty()) {
                    drops.add(seed.copy());
                    counts.bountiful++;
                }
            }

            if (!seed.isEmpty()) {
                BlockState young = PlantClassifier.seedlingPreservingProperties(state);
                level.setBlock(at, young, 3);
                if (preserveExternalTraits) {
                    ForsakenBridge.cropTraitsPlanted(level, at, young, seed);
                }
                counts.replanted++;
            } else {
                level.destroyBlock(at, false);
            }

            for (ItemStack drop : drops) {
                if (!drop.isEmpty()) {
                    Block.popResource(level, at, drop);
                }
            }
            level.levelEvent(2001, at, Block.getId(state));
            counts.reaped++;
        } finally {
            QualityFoodBridge.pop(qfPushed);
        }
    }

    private static void harvestWholeBreak(
            ServerLevel level,
            ServerPlayer player,
            BlockPos at,
            BlockState state,
            double bonus,
            HarvestCounts counts
    ) {
        if (!canHarvestBlock(level, player, at, state)) {
            return;
        }
        boolean qfPushed = QualityFoodBridge.push(level, at, state, player);
        try {
            BlockEntity be = level.getBlockEntity(at);
            RolledDrops rolled = ForsakenBridge.rollDrops(level, at, state, be, player, reapingTool(player));
            if (rolled == null) {
                return;
            }
            List<ItemStack> drops = new ArrayList<>(rolled.items);
            if (rolled.experience > 0) {
                state.getBlock().popExperience(level, at, rolled.experience);
            }
            if (bonus > 0.0 && !drops.isEmpty() && player.getRandom().nextDouble() < bonus) {
                for (ItemStack drop : new ArrayList<>(drops)) {
                    drops.add(drop.copy());
                }
                counts.bountiful++;
            }
            level.destroyBlock(at, false);
            for (ItemStack drop : drops) {
                if (!drop.isEmpty()) {
                    Block.popResource(level, at, drop);
                }
            }
            level.levelEvent(2001, at, Block.getId(state));
            counts.reaped++;
        } finally {
            QualityFoodBridge.pop(qfPushed);
        }
    }

    private static void harvestCaneColumnTopDown(
            ServerLevel level,
            ServerPlayer player,
            BlockPos start,
            Block caneBlock,
            double bonus,
            Set<BlockPos> visited,
            HarvestCounts counts
    ) {
        BlockPos base = start;
        int stepsDown = 0;
        while (stepsDown < MAX_CANE_SCAN_HEIGHT && level.getBlockState(base.below()).is(caneBlock)) {
            base = base.below();
            stepsDown++;
        }
        List<BlockPos> upperSegments = new ArrayList<>();
        BlockPos cursor = base.above();
        int stepsUp = 0;
        while (stepsUp < MAX_CANE_SCAN_HEIGHT && level.getBlockState(cursor).is(caneBlock)) {
            upperSegments.add(cursor);
            cursor = cursor.above();
            stepsUp++;
        }
        for (int i = upperSegments.size() - 1; i >= 0; i--) {
            BlockPos segPos = upperSegments.get(i);
            if (!visited.add(segPos)) {
                continue;
            }
            BlockState segState = level.getBlockState(segPos);
            if (segState.is(caneBlock)) {
                harvestWholeBreak(level, player, segPos, segState, bonus, counts);
            }
        }
    }

    private static boolean isGrownGourd(ServerLevel level, BlockPos pos, BlockState state) {
        for (Direction side : Direction.Plane.HORIZONTAL) {
            BlockState neighbor = level.getBlockState(pos.relative(side));
            if (neighbor.getBlock() instanceof AttachedStemBlock
                    && neighbor.getValue(AttachedStemBlock.FACING) == side.getOpposite()) {
                return true;
            }
        }
        BlockState below = level.getBlockState(pos.below());
        if (PlantClassifier.PF_ATTACHED_FENCED_STEM.equals(below.getBlock().getClass().getName())) {
            return ModBridge.matchesAttachedFencedStemFruit(below.getBlock(), state);
        }
        return false;
    }

    private static Direction chooseHarvestFace(ServerLevel level, BlockPos at, PlantKind kind) {
        if (PlantClassifier.isLeafOrHanging(kind)) {
            if (level.getBlockState(at.below()).canBeReplaced()) {
                return Direction.DOWN;
            }
            for (Direction dir : Direction.Plane.HORIZONTAL) {
                if (level.getBlockState(at.relative(dir)).canBeReplaced()) {
                    return dir;
                }
            }
            return Direction.DOWN;
        }
        if (level.getBlockState(at.above()).canBeReplaced()) {
            return Direction.UP;
        }
        if (level.getBlockState(at.below()).canBeReplaced()) {
            return Direction.DOWN;
        }
        for (Direction dir : Direction.Plane.HORIZONTAL) {
            if (level.getBlockState(at.relative(dir)).canBeReplaced()) {
                return dir;
            }
        }
        return Direction.UP;
    }

    private static Set<UUID> snapshotItemUuids(ServerLevel level, BlockPos at) {
        List<ItemEntity> items = level.getEntitiesOfClass(ItemEntity.class, new AABB(at).inflate(2.5));
        Set<UUID> ids = new HashSet<>(Math.max(4, items.size() * 2));
        for (ItemEntity item : items) {
            ids.add(item.getUUID());
        }
        return ids;
    }

    private static void applyInPlaceBounty(
            ServerLevel level,
            ServerPlayer player,
            BlockPos at,
            Set<UUID> before,
            ItemStack directFruitFallback,
            double bonus,
            HarvestCounts counts
    ) {
        if (bonus <= 0.0 || player.getRandom().nextDouble() >= bonus) {
            return;
        }
        List<ItemStack> spawned = new ArrayList<>();
        for (ItemEntity entity : level.getEntitiesOfClass(ItemEntity.class, new AABB(at).inflate(2.5))) {
            if (entity.isAlive() && !before.contains(entity.getUUID()) && !entity.getItem().isEmpty()) {
                spawned.add(entity.getItem().copy());
            }
        }
        if (!spawned.isEmpty()) {
            for (ItemStack extra : spawned) {
                Block.popResource(level, at, extra);
            }
            counts.bountiful++;
        } else if (directFruitFallback != null && !directFruitFallback.isEmpty()) {
            Block.popResource(level, at, directFruitFallback.copy());
            counts.bountiful++;
        }
    }

    private static BlockState advanceCropPreservingProperties(BlockState state, CropBlock crop, int nextAge) {
        IntegerProperty ageProp = PlantClassifier.findAgeProperty(state);
        if (ageProp != null && ageProp.getPossibleValues().contains(nextAge)) {
            return state.setValue(ageProp, nextAge);
        }
        return crop.getStateForAge(nextAge);
    }

    private static void emitGrowthParticles(ServerLevel level, BlockPos at) {
        level.sendParticles(
                ParticleTypes.HAPPY_VILLAGER,
                at.getX() + 0.5,
                at.getY() + 0.6,
                at.getZ() + 0.5,
                3,
                0.25,
                0.25,
                0.25,
                0.0
        );
    }

    private static ItemStack reapingTool(Player player) {
        ItemStack hand = player.getMainHandItem();
        if (!hand.isEmpty() && (hand.getItem() instanceof HoeItem
                || hand.canPerformAction(ItemAbilities.HOE_TILL))) {
            return hand.copy();
        }
        return new ItemStack(Items.WOODEN_HOE);
    }

    private static ItemStack takeSeed(
            List<ItemStack> drops, ServerLevel level, BlockPos pos, BlockState state) {
        ItemStack seed = state.getCloneItemStack(level, pos, false);
        if (seed.isEmpty()) {
            return ItemStack.EMPTY;
        }
        for (int i = 0; i < drops.size(); i++) {
            ItemStack candidate = drops.get(i);
            if (!candidate.is(seed.getItem())) {
                continue;
            }
            ItemStack taken = candidate.split(1);
            if (candidate.isEmpty()) {
                drops.remove(i);
            }
            return taken;
        }
        return ItemStack.EMPTY;
    }

    private static final class HarvestCounts {
        int reaped;
        int replanted;
        int bountiful;
    }

    private record RolledDrops(List<ItemStack> items, int experience) {}

    /** Reflective bridge to Forsaken Relics' ability, drop, and crop-trait helpers. */
    private static final class ForsakenBridge {
        private static volatile int initState; // 0 = uninit, 1 = ready, -1 = failed
        private static Method abilityMethod;
        private static Method usableMethod;
        private static Method statMethod;
        private static Method rankMethod;
        private static Method modeMethod;
        private static Method experienceMethod;
        private static Method metricMethod;
        private static Method relicDropsRoll;
        private static Method resultItems;
        private static Method resultExperience;
        private static Method cropTraitsPlanted;

        static boolean ensureReady(ClassLoader cl) {
            int state = initState;
            if (state != 0) {
                return state > 0;
            }
            synchronized (ForsakenBridge.class) {
                if (initState != 0) {
                    return initState > 0;
                }
                try {
                    Class<?> relicIface = Class.forName("com.forsakenrelics.relic.ForsakenRelic", false, cl);
                    abilityMethod = relicIface.getMethod("ability", LivingEntity.class, ItemStack.class, String.class);

                    Class<?> abilityIface = Class.forName("com.forsakenrelics.relic.Ability", false, cl);
                    usableMethod = abilityIface.getMethod("usable");
                    statMethod = abilityIface.getMethod("stat", String.class);
                    rankMethod = abilityIface.getMethod("rank", String.class);
                    modeMethod = abilityIface.getMethod("mode");
                    experienceMethod = abilityIface.getMethod("experience", String.class, double.class);
                    metricMethod = abilityIface.getMethod("metric", String.class, double.class);

                    Class<?> relicDrops = Class.forName("com.forsakenrelics.RelicDrops", false, cl);
                    relicDropsRoll = relicDrops.getMethod(
                            "roll",
                            ServerLevel.class,
                            BlockPos.class,
                            BlockState.class,
                            BlockEntity.class,
                            ServerPlayer.class,
                            ItemStack.class
                    );
                    Class<?> dropsResult = Class.forName("com.forsakenrelics.RelicDrops$Result", false, cl);
                    resultItems = dropsResult.getMethod("items");
                    resultExperience = dropsResult.getMethod("experience");

                    Class<?> cropTraits = Class.forName("com.forsakenrelics.CropTraitsHook", false, cl);
                    cropTraitsPlanted = cropTraits.getMethod(
                            "planted", Level.class, BlockPos.class, BlockState.class, ItemStack.class);

                    initState = 1;
                    return true;
                } catch (Throwable t) {
                    initState = -1;
                    LOGGER.warn("Disabling ReForging Harvest Goddess Band compat due to missing Forsaken Relics API", t);
                    return false;
                }
            }
        }

        static Object ability(Object relic, LivingEntity entity, ItemStack stack, String name) {
            try {
                return abilityMethod.invoke(relic, entity, stack, name);
            } catch (Throwable t) {
                return null;
            }
        }

        static boolean usable(Object ability) {
            try {
                return Boolean.TRUE.equals(usableMethod.invoke(ability));
            } catch (Throwable t) {
                return false;
            }
        }

        static double stat(Object ability, String name) {
            try {
                return ((Number) statMethod.invoke(ability, name)).doubleValue();
            } catch (Throwable t) {
                return 0.0;
            }
        }

        static boolean rank(Object ability, String name) {
            try {
                return Boolean.TRUE.equals(rankMethod.invoke(ability, name));
            } catch (Throwable t) {
                return false;
            }
        }

        static String mode(Object ability) {
            try {
                return (String) modeMethod.invoke(ability);
            } catch (Throwable t) {
                return "crops";
            }
        }

        static void experience(Object ability, String source, double amount) {
            try {
                experienceMethod.invoke(ability, source, amount);
            } catch (Throwable ignored) {
            }
        }

        static void metric(Object ability, String name, double delta) {
            try {
                metricMethod.invoke(ability, name, delta);
            } catch (Throwable ignored) {
            }
        }

        @SuppressWarnings("unchecked")
        static RolledDrops rollDrops(
                ServerLevel level,
                BlockPos pos,
                BlockState state,
                BlockEntity be,
                ServerPlayer player,
                ItemStack tool
        ) {
            try {
                Object result = relicDropsRoll.invoke(null, level, pos, state, be, player, tool);
                List<ItemStack> items = (List<ItemStack>) resultItems.invoke(result);
                int exp = ((Integer) resultExperience.invoke(result)).intValue();
                return new RolledDrops(items, exp);
            } catch (Throwable t) {
                LOGGER.debug("RelicDrops.roll failed at {} for {}", pos, state, t);
                return null;
            }
        }

        static void cropTraitsPlanted(Level level, BlockPos pos, BlockState state, ItemStack seed) {
            try {
                cropTraitsPlanted.invoke(null, level, pos, state, seed);
            } catch (Throwable ignored) {
            }
        }
    }

    /** Optional reflective bridge to Quality Food's DropData context. */
    private static final class QualityFoodBridge {
        private static volatile int initState; // 0 = uninit, 1 = available, -1 = absent
        private static ThreadLocal<Object> dropDataCurrent;
        private static Constructor<?> dropDataCtor;
        private static Method levelDataGet;

        @SuppressWarnings("unchecked")
        private static boolean ensureReady() {
            int state = initState;
            if (state != 0) {
                return state > 0;
            }
            synchronized (QualityFoodBridge.class) {
                if (initState != 0) {
                    return initState > 0;
                }
                try {
                    ClassLoader cl = HarvestBandCompat.class.getClassLoader();
                    Class<?> dropDataCls = Class.forName("de.cadentem.quality_food.util.DropData", false, cl);
                    Class<?> qualityCls = Class.forName("de.cadentem.quality_food.core.codecs.Quality", false, cl);
                    Class<?> levelDataCls = Class.forName(
                            "de.cadentem.quality_food.core.attachments.LevelData", false, cl);
                    Field currentField = dropDataCls.getField("CURRENT");
                    dropDataCurrent = (ThreadLocal<Object>) currentField.get(null);
                    dropDataCtor = dropDataCls.getConstructor(
                            qualityCls, BlockPos.class, BlockState.class, Player.class, BlockState.class);
                    levelDataGet = levelDataCls.getMethod("get", LevelAccessor.class, BlockPos.class, boolean.class);
                    initState = 1;
                    return true;
                } catch (Throwable ignored) {
                    initState = -1;
                    return false;
                }
            }
        }

        static boolean push(ServerLevel level, BlockPos pos, BlockState state, ServerPlayer player) {
            if (!ensureReady()) {
                return false;
            }
            try {
                if (dropDataCurrent.get() != null) {
                    return false;
                }
                Object quality = levelDataGet.invoke(null, level, pos, Boolean.TRUE);
                Object data = dropDataCtor.newInstance(quality, pos, state, player, level.getBlockState(pos.below()));
                dropDataCurrent.set(data);
                return true;
            } catch (Throwable ignored) {
                return false;
            }
        }

        static void pop(boolean pushed) {
            if (pushed && dropDataCurrent != null) {
                dropDataCurrent.remove();
            }
        }
    }

    /** Optional reflective helpers for specific third-party crop and fruit mods. */
    private static final class ModBridge {
        private static volatile int cropariumState;
        private static Method cropariumHarvest;

        private static volatile int pfStemState;
        private static Field pfStemFruitField;

        private static volatile int ptState;
        private static Method ptIsMaxAge;

        private static volatile int ffState;
        private static Method ffHasFruit;
        private static Field ffTypeField;
        private static Field ffFruitSupplierField;

        private static volatile int fotPomeState;
        private static Method fotPickShort;
        private static Method fotPickTall;

        static boolean invokeCropariumHarvest(
                ServerLevel level, BlockPos pos, BlockState state, ServerPlayer player) {
            if (cropariumState == 0) {
                synchronized (ModBridge.class) {
                    if (cropariumState == 0) {
                        try {
                            Class<?> proc = Class.forName(
                                    "cn.cp.lib.procedures.HarvestCropAndDropProcedure",
                                    false,
                                    state.getBlock().getClass().getClassLoader()
                            );
                            cropariumHarvest = proc.getMethod(
                                    "execute",
                                    LevelAccessor.class,
                                    double.class,
                                    double.class,
                                    double.class,
                                    BlockState.class,
                                    Entity.class
                            );
                            cropariumState = 1;
                        } catch (Throwable t) {
                            cropariumState = -1;
                        }
                    }
                }
            }
            if (cropariumState <= 0) {
                return false;
            }
            try {
                cropariumHarvest.invoke(
                        null, level, (double) pos.getX(), (double) pos.getY(), (double) pos.getZ(), state, player);
                return true;
            } catch (Throwable t) {
                LOGGER.debug("Croparium harvest procedure failed at {}", pos, t);
                return false;
            }
        }

        @SuppressWarnings("unchecked")
        static boolean matchesAttachedFencedStemFruit(Block stemBlock, BlockState aboveState) {
            if (pfStemState == 0) {
                synchronized (ModBridge.class) {
                    if (pfStemState == 0) {
                        try {
                            Class<?> cls = Class.forName(
                                    PlantClassifier.PF_ATTACHED_FENCED_STEM,
                                    false,
                                    stemBlock.getClass().getClassLoader()
                            );
                            pfStemFruitField = cls.getDeclaredField("fruit");
                            pfStemFruitField.setAccessible(true);
                            pfStemState = 1;
                        } catch (Throwable t) {
                            pfStemState = -1;
                        }
                    }
                }
            }
            if (pfStemState <= 0) {
                return false;
            }
            try {
                Object key = pfStemFruitField.get(stemBlock);
                if (key instanceof ResourceKey<?> rk) {
                    return aboveState.is((ResourceKey<Block>) rk);
                }
            } catch (Throwable ignored) {
            }
            return false;
        }

        static int productiveFarmingHarvestedAge(Block block) {
            try {
                Method m = block.getClass().getMethod("getHarvestedAge");
                return ((Integer) m.invoke(block)).intValue();
            } catch (Throwable ignored) {
                return 0;
            }
        }

        static void productiveFarmingPostHarvest(BlockState state, ServerLevel level, BlockPos pos, ServerPlayer player) {
            try {
                Class<?> c = state.getBlock().getClass();
                while (c != null && c != Block.class) {
                    try {
                        Method m = c.getDeclaredMethod(
                                "postHarvest", BlockState.class, Level.class, BlockPos.class, Player.class);
                        m.setAccessible(true);
                        m.invoke(state.getBlock(), state, level, pos, player);
                        return;
                    } catch (NoSuchMethodException ignored) {
                        c = c.getSuperclass();
                    }
                }
            } catch (Throwable ignored) {
            }
        }

        static boolean isProductiveTreesFruitRipe(BlockState state) {
            if (ptState == 0) {
                synchronized (ModBridge.class) {
                    if (ptState == 0) {
                        try {
                            Class<?> cls = Class.forName(
                                    "cy.jdkdigital.productivetrees.common.block.ProductiveFruitBlock",
                                    false,
                                    state.getBlock().getClass().getClassLoader()
                            );
                            ptIsMaxAge = cls.getMethod("isMaxAge", BlockState.class);
                            ptState = 1;
                        } catch (Throwable t) {
                            ptState = -1;
                        }
                    }
                }
            }
            if (ptState > 0) {
                try {
                    return Boolean.TRUE.equals(ptIsMaxAge.invoke(null, state));
                } catch (Throwable ignored) {
                }
            }
            return PlantClassifier.isAtMaxIntProperty(state, PlantClassifier.findAgeProperty(state));
        }

        static boolean isFruitfulFunLeafRipe(ServerLevel level, BlockPos pos, BlockState state) {
            ensureFruitfulFun(state.getBlock().getClass().getClassLoader());
            if (ffState > 0) {
                try {
                    return Boolean.TRUE.equals(ffHasFruit.invoke(state.getBlock(), state, level, pos));
                } catch (Throwable ignored) {
                }
            }
            return PlantClassifier.isAtMaxIntProperty(state, PlantClassifier.findAgeProperty(state));
        }

        static ItemStack resolveFruitfulFunFruit(BlockState state) {
            Block block = state.getBlock();
            if ("snownee.fruits.pomegranate.block.HangingFruitBlock".equals(block.getClass().getName())) {
                return block.asItem().getDefaultInstance();
            }
            ensureFruitfulFun(block.getClass().getClassLoader());
            if (ffState > 0) {
                try {
                    Object holderObj = ffTypeField.get(block);
                    if (holderObj instanceof Holder<?> holder) {
                        Object fruitType = holder.value();
                        Object supplierObj = ffFruitSupplierField.get(fruitType);
                        if (supplierObj instanceof Supplier<?> sup && sup.get() instanceof Item item) {
                            return item.getDefaultInstance();
                        }
                    }
                } catch (Throwable ignored) {
                }
            }
            return ItemStack.EMPTY;
        }

        private static void ensureFruitfulFun(ClassLoader cl) {
            if (ffState != 0) {
                return;
            }
            synchronized (ModBridge.class) {
                if (ffState != 0) {
                    return;
                }
                try {
                    Class<?> leavesCls = Class.forName("snownee.fruits.block.FruitLeavesBlock", false, cl);
                    ffHasFruit = leavesCls.getMethod("hasFruit", BlockState.class, Level.class, BlockPos.class);
                    ffTypeField = leavesCls.getField("type");
                    Class<?> typeCls = Class.forName("snownee.fruits.FruitType", false, cl);
                    ffFruitSupplierField = typeCls.getField("fruit");
                    ffState = 1;
                } catch (Throwable t) {
                    ffState = -1;
                }
            }
        }

        static ItemStack resolveSushiAvocado() {
            return BuiltInRegistries.ITEM
                    .getOptional(Identifier.fromNamespaceAndPath("sushigocrafting", "avocado"))
                    .map(Item::getDefaultInstance)
                    .orElse(ItemStack.EMPTY);
        }

        static boolean invokeFishOfThievesPick(BlockState state, ServerLevel level, BlockPos pos, ServerPlayer player) {
            if (fotPomeState == 0) {
                synchronized (ModBridge.class) {
                    if (fotPomeState == 0) {
                        try {
                            ClassLoader cl = state.getBlock().getClass().getClassLoader();
                            Class<?> shortCls = Class.forName(
                                    "com.stevekung.fishofthieves.block.PomegranatePlantBlock", false, cl);
                            fotPickShort = shortCls.getMethod(
                                    "pick", BlockState.class, Level.class, BlockPos.class, Entity.class);
                            Class<?> tallCls = Class.forName(
                                    "com.stevekung.fishofthieves.block.TallPomegranatePlantBlock", false, cl);
                            fotPickTall = tallCls.getMethod(
                                    "pick", BlockState.class, Level.class, BlockPos.class, Entity.class);
                            fotPomeState = 1;
                        } catch (Throwable t) {
                            fotPomeState = -1;
                        }
                    }
                }
            }
            if (fotPomeState <= 0) {
                return false;
            }
            try {
                Method pick = PlantClassifier.classify(state.getBlock()) == PlantKind.FOT_TALL_POMEGRANATE
                        ? fotPickTall
                        : fotPickShort;
                pick.invoke(null, state, level, pos, player);
                return true;
            } catch (Throwable t) {
                LOGGER.debug("Fish of Thieves pomegranate pick failed at {}", pos, t);
                return false;
            }
        }
    }
}
