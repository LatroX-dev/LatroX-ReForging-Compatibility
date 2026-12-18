package net.latrox.reforging.harvestband;

import java.lang.reflect.Method;
import java.util.Locale;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.AttachedStemBlock;
import net.minecraft.world.level.block.BambooStalkBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.BonemealableBlock;
import net.minecraft.world.level.block.CactusBlock;
import net.minecraft.world.level.block.CaveVines;
import net.minecraft.world.level.block.CocoaBlock;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.NetherWartBlock;
import net.minecraft.world.level.block.PitcherCropBlock;
import net.minecraft.world.level.block.StemBlock;
import net.minecraft.world.level.block.SugarCaneBlock;
import net.minecraft.world.level.block.SweetBerryBushBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.phys.BlockHitResult;

/**
 * Classifies vanilla and modded plants for ReForging's Harvest Goddess Band
 * compatibility using {@link ClassValue} caches and zero hard third-party imports.
 */
public final class PlantClassifier {
    public static final TagKey<Block> CROPARIUM_CROPS_TAG =
            TagKey.create(Registries.BLOCK, Identifier.fromNamespaceAndPath("cp_lib", "crops"));

    private static final String PF_PREFIX = "cy.jdkdigital.productivefarming.common.block.";
    private static final String PT_PREFIX = "cy.jdkdigital.productivetrees.common.block.";
    private static final String FF_PREFIX = "snownee.fruits.";
    private static final String FD_PREFIX = "vectorwing.farmersdelight.common.block.";
    private static final String CROPTOPIA_PREFIX = "com.epherical.croptopia.blocks.";
    private static final String BAKERIES_PREFIX = "com.renyigesai.bakeries.common.blocks.";
    private static final String RU_PREFIX = "net.regions_unexplored.block.type.";
    private static final String FOT_PREFIX = "com.stevekung.fishofthieves.block.";

    public static final String PF_ATTACHED_FENCED_STEM = PF_PREFIX + "AttachedFencedStemBlock";

    public enum BandMode {
        CROPS,
        EVERYTHING,
        GATHER;

        public static BandMode of(String raw) {
            if (raw == null) {
                return CROPS;
            }
            try {
                return valueOf(raw.toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException ignored) {
                return CROPS;
            }
        }
    }

    public enum PlantKind {
        EXCLUDED(false, false, false),
        GROWTH_ONLY_PLANT(false, false, true),

        PF_FIELD_CROP(true, false, true),
        PF_DOUBLE_CROP(true, true, true),
        PF_EVERYTHING(false, false, true),

        CROPARIUM_MARINE(true, false, false),

        CROPTOPIA_FIELD(true, false, true),
        CROPTOPIA_LEAF(false, false, true),

        FD_TOMATO(false, false, true),
        FD_RICE_PANICLES(true, false, true),
        FD_MUSHROOM_COLONY(false, false, true),

        BAKERIES_REAP(true, false, true),
        XP_BERRY_BUSH(false, false, true),
        OCCULTISM_REPLANTABLE(true, false, true),

        PT_FRUIT_LEAF(false, false, true),
        FF_FRUIT_LEAF(false, false, true),
        FF_HANGING_FRUIT(false, false, false),
        SUSHI_AVOCADO_LEAF(false, false, true),
        RU_APPLE_LEAF(false, false, true),
        RU_DUSKMELON(false, false, true),
        SWEET_BERRY_BUSH(false, false, true),
        CAVE_VINES(false, false, true),
        YCB_PRICKLY_PEACH(false, false, true),
        HEXTALE_CRYSTAL_CANE(false, false, true),

        FOT_POMEGRANATE(false, false, true),
        FOT_TALL_POMEGRANATE(false, true, true),
        FOT_PINEAPPLE(true, true, true),
        FOT_TREE_FRUIT(false, false, true),
        FOT_BANANA(false, false, true),

        VANILLA_PITCHER(true, true, true),
        GROWABLE_ORE_CANE(false, false, true),
        TALL_CANE(false, false, false),

        GENERIC_FIELD_CROP(true, false, true),
        GENERIC_EVERYTHING_CROP(false, false, true),
        DEFAULT(false, false, false);

        public final boolean allowedInCropsMode;
        public final boolean redirectUpperToLower;
        public final boolean growthEligible;

        PlantKind(boolean allowedInCropsMode, boolean redirectUpperToLower, boolean growthEligible) {
            this.allowedInCropsMode = allowedInCropsMode;
            this.redirectUpperToLower = redirectUpperToLower;
            this.growthEligible = growthEligible;
        }
    }

    private static final ClassValue<PlantKind> KIND_CACHE = new ClassValue<>() {
        @Override
        protected PlantKind computeValue(Class<?> type) {
            return classifyClass(type);
        }
    };

    private static final ClassValue<Boolean> CUSTOM_USE_WITHOUT_ITEM = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            return hasCustomUseWithoutItemUncached(type);
        }
    };

    private PlantClassifier() {}

    public static PlantKind classify(Block block) {
        if (block == null) {
            return PlantKind.DEFAULT;
        }
        return KIND_CACHE.get(block.getClass());
    }

    public static PlantKind classifyClass(Class<?> blockClass) {
        if (blockClass == null) {
            return PlantKind.DEFAULT;
        }
        // Walk from most-specific subclass upward so subclass overrides win over base classes.
        for (Class<?> c = blockClass; c != null && c != Block.class && c != Object.class; c = c.getSuperclass()) {
            PlantKind exact = classifyExactClassName(c.getName());
            if (exact != null) {
                return exact;
            }
        }
        if (AttachedStemBlock.class.isAssignableFrom(blockClass)
                || StemBlock.class.isAssignableFrom(blockClass)) {
            return PlantKind.EXCLUDED;
        }
        if (SweetBerryBushBlock.class.isAssignableFrom(blockClass)) {
            return PlantKind.SWEET_BERRY_BUSH;
        }
        if (CaveVines.class.isAssignableFrom(blockClass)) {
            return PlantKind.CAVE_VINES;
        }
        if (SugarCaneBlock.class.isAssignableFrom(blockClass)
                || CactusBlock.class.isAssignableFrom(blockClass)
                || BambooStalkBlock.class.isAssignableFrom(blockClass)) {
            return PlantKind.TALL_CANE;
        }
        if (PitcherCropBlock.class.isAssignableFrom(blockClass)) {
            return PlantKind.VANILLA_PITCHER;
        }
        if (NetherWartBlock.class.isAssignableFrom(blockClass)
                || CocoaBlock.class.isAssignableFrom(blockClass)) {
            return PlantKind.GENERIC_EVERYTHING_CROP;
        }
        if (CropBlock.class.isAssignableFrom(blockClass)) {
            return PlantKind.GENERIC_FIELD_CROP;
        }
        return PlantKind.DEFAULT;
    }

    /**
     * Exact class-name dispatch for known modded plant hierarchies. Ordered by walking
     * from the leaf class upward so subclasses (e.g. {@code LeafCropBlock}, {@code BerryBushBlock},
     * {@code DoubleCropBlock}, {@code ProductiveDrippyFruitBlock}, {@code HangingFruitLeavesBlock})
     * are always classified before their parent crop/leaves classes.
     */
    public static PlantKind classifyExactClassName(String name) {
        return switch (name) {
            // Productive Farming (subclasses before ProductiveCropBlock)
            case PF_PREFIX + "BerryBushBlock",
                 PF_PREFIX + "FencedPlantLeafBlock",
                 PF_PREFIX + "MushroomGrowthBlock" -> PlantKind.PF_EVERYTHING;
            case PF_PREFIX + "DoubleCropBlock" -> PlantKind.PF_DOUBLE_CROP;
            case PF_PREFIX + "ProductiveCropBlock" -> PlantKind.PF_FIELD_CROP;
            case PF_ATTACHED_FENCED_STEM -> PlantKind.EXCLUDED;

            // Croparium marine crop (regular Croparium crops use #cp_lib:crops tag)
            case "cn.cp.lib.block.SeaHeartCropBlock" -> PlantKind.CROPARIUM_MARINE;

            // Croptopia (LeafCropBlock before CroptopiaCropBlock)
            case CROPTOPIA_PREFIX + "LeafCropBlock" -> PlantKind.CROPTOPIA_LEAF;
            case CROPTOPIA_PREFIX + "CroptopiaCropBlock" -> PlantKind.CROPTOPIA_FIELD;

            // Farmer's Delight
            case FD_PREFIX + "TomatoBlock" -> PlantKind.FD_TOMATO;
            case FD_PREFIX + "RicePaniclesBlock" -> PlantKind.FD_RICE_PANICLES;
            case FD_PREFIX + "MushroomColonyBlock" -> PlantKind.FD_MUSHROOM_COLONY;
            case FD_PREFIX + "BuddingTomatoBlock",
                 FD_PREFIX + "RiceBlock" -> PlantKind.GROWTH_ONLY_PLANT;

            // Bakeries
            case BAKERIES_PREFIX + "ReapCropBlock" -> PlantKind.BAKERIES_REAP;

            // XP Obelisk
            case "com.notker.xp_storage.blocks.XpBerrieBushBlock" -> PlantKind.XP_BERRY_BUSH;

            // Occultism
            case "com.klikli_dev.occultism.common.block.crops.ReplantableCropsBlock" ->
                    PlantKind.OCCULTISM_REPLANTABLE;

            // Productive Trees (DrippyFruitBlock before ProductiveFruitBlock)
            case PT_PREFIX + "ProductiveDrippyFruitBlock" -> PlantKind.GROWTH_ONLY_PLANT;
            case PT_PREFIX + "ProductiveFruitBlock" -> PlantKind.PT_FRUIT_LEAF;

            // Fruitful Fun (HangingFruitLeavesBlock before FruitLeavesBlock)
            case FF_PREFIX + "pomegranate.block.HangingFruitLeavesBlock" -> PlantKind.GROWTH_ONLY_PLANT;
            case FF_PREFIX + "pomegranate.block.HangingFruitBlock" -> PlantKind.FF_HANGING_FRUIT;
            case FF_PREFIX + "block.FruitLeavesBlock" -> PlantKind.FF_FRUIT_LEAF;

            // Sushi Go Crafting
            case "com.buuz135.sushigocrafting.block.plant.AvocadoLeavesBlock" -> PlantKind.SUSHI_AVOCADO_LEAF;

            // Regions Unexplored
            case RU_PREFIX + "leaves.AppleLeavesBlock" -> PlantKind.RU_APPLE_LEAF;
            case RU_PREFIX + "food.DuskmelonBlock" -> PlantKind.RU_DUSKMELON;

            // YUNG's Cave Biomes
            case "com.yungnickyoung.minecraft.yungscavebiomes.block.PricklyPeachCactusBlock" ->
                    PlantKind.YCB_PRICKLY_PEACH;

            // Hextale
            case "com.pockyl.hextale.garden.CrystalCaneBlock" -> PlantKind.HEXTALE_CRYSTAL_CANE;

            // Fish of Thieves
            case FOT_PREFIX + "PomegranatePlantBlock" -> PlantKind.FOT_POMEGRANATE;
            case FOT_PREFIX + "TallPomegranatePlantBlock" -> PlantKind.FOT_TALL_POMEGRANATE;
            case FOT_PREFIX + "PineappleCropBlock" -> PlantKind.FOT_PINEAPPLE;
            case FOT_PREFIX + "AbstractMangoFruitBlock",
                 FOT_PREFIX + "CoconutFruitBlock" -> PlantKind.FOT_TREE_FRUIT;
            case FOT_PREFIX + "BananaClusterPlantBlock" -> PlantKind.FOT_BANANA;

            // Growable Ores
            case "com.skniro.growableores.block.init.GrowableOreCaneBlock" -> PlantKind.GROWABLE_ORE_CANE;

            default -> null;
        };
    }

    public static boolean isAllowedInMode(PlantKind kind, BandMode mode) {
        if (mode == BandMode.GATHER || kind == PlantKind.EXCLUDED || kind == PlantKind.GROWTH_ONLY_PLANT) {
            return false;
        }
        return mode == BandMode.EVERYTHING || kind.allowedInCropsMode;
    }

    public static boolean isGrowthTarget(BlockState state) {
        Block block = state.getBlock();
        if (!(block instanceof BonemealableBlock)) {
            return false;
        }
        PlantKind kind = classify(block);
        if (kind.growthEligible) {
            return true;
        }
        if (block instanceof StemBlock) {
            return true;
        }
        return state.is(BlockTags.CROPS) || state.is(BlockTags.SAPLINGS);
    }

    public static boolean isProductiveFarmingCrop(PlantKind kind) {
        return kind == PlantKind.PF_FIELD_CROP
                || kind == PlantKind.PF_DOUBLE_CROP
                || kind == PlantKind.PF_EVERYTHING;
    }

    public static boolean isLeafOrHanging(PlantKind kind) {
        return kind == PlantKind.PT_FRUIT_LEAF
                || kind == PlantKind.FF_FRUIT_LEAF
                || kind == PlantKind.FF_HANGING_FRUIT
                || kind == PlantKind.SUSHI_AVOCADO_LEAF
                || kind == PlantKind.RU_APPLE_LEAF
                || kind == PlantKind.CROPTOPIA_LEAF
                || kind == PlantKind.CAVE_VINES;
    }

    public static boolean hasCustomUseWithoutItem(Class<?> blockClass) {
        return blockClass != null && CUSTOM_USE_WITHOUT_ITEM.get(blockClass);
    }

    private static boolean hasCustomUseWithoutItemUncached(Class<?> blockClass) {
        for (Class<?> c = blockClass; c != null && c != BlockBehaviour.class && c != Object.class; c = c.getSuperclass()) {
            if (c == CropBlock.class || c == Block.class) {
                continue;
            }
            try {
                Method m = c.getDeclaredMethod(
                        "useWithoutItem",
                        BlockState.class,
                        Level.class,
                        net.minecraft.core.BlockPos.class,
                        Player.class,
                        BlockHitResult.class
                );
                if (m != null) {
                    return true;
                }
            } catch (NoSuchMethodException ignored) {
            } catch (Throwable ignored) {
                return false;
            }
        }
        return false;
    }

    public static IntegerProperty findAgeProperty(BlockState state) {
        IntegerProperty fallback = null;
        for (Property<?> prop : state.getProperties()) {
            if (prop instanceof IntegerProperty ip) {
                String name = ip.getName();
                if ("age".equals(name)) {
                    return ip;
                }
                if (fallback == null && name.endsWith("_age")) {
                    fallback = ip;
                }
            }
        }
        return fallback;
    }

    public static IntegerProperty findIntProperty(BlockState state, String name) {
        for (Property<?> prop : state.getProperties()) {
            if (prop instanceof IntegerProperty ip && name.equals(ip.getName())) {
                return ip;
            }
        }
        return null;
    }

    public static BooleanProperty findBoolProperty(BlockState state, String name) {
        for (Property<?> prop : state.getProperties()) {
            if (prop instanceof BooleanProperty bp && name.equals(bp.getName())) {
                return bp;
            }
        }
        return null;
    }

    public static int maxOf(IntegerProperty prop) {
        int max = Integer.MIN_VALUE;
        for (Integer value : prop.getPossibleValues()) {
            if (value > max) {
                max = value;
            }
        }
        return max == Integer.MIN_VALUE ? 0 : max;
    }

    public static boolean isAtMaxIntProperty(BlockState state, IntegerProperty prop) {
        return prop != null && state.getValue(prop) >= maxOf(prop);
    }

    public static boolean isBoolTrue(BlockState state, String name) {
        BooleanProperty bp = findBoolProperty(state, name);
        return bp != null && Boolean.TRUE.equals(state.getValue(bp));
    }

    public static BlockState resetAgePreservingProperties(BlockState state, IntegerProperty ageProp, int newAge) {
        if (ageProp == null || !state.hasProperty(ageProp)) {
            return state;
        }
        if (ageProp.getPossibleValues().contains(newAge)) {
            return state.setValue(ageProp, newAge);
        }
        return state;
    }

    public static BlockState seedlingPreservingProperties(BlockState ripe) {
        Block block = ripe.getBlock();
        IntegerProperty ageProp = findAgeProperty(ripe);
        if (ageProp != null && ageProp.getPossibleValues().contains(0)) {
            return ripe.setValue(ageProp, 0);
        }
        if (block instanceof CropBlock crop) {
            BlockState young = crop.getStateForAge(0);
            for (Property<?> property : ripe.getProperties()) {
                if (young.hasProperty(property) && !"age".equals(property.getName())
                        && !property.getName().endsWith("_age")) {
                    young = copyProperty(young, ripe, property);
                }
            }
            return young;
        }
        return block.defaultBlockState();
    }

    private static <T extends Comparable<T>> BlockState copyProperty(
            BlockState to, BlockState from, Property<T> property) {
        return to.setValue(property, from.getValue(property));
    }
}
