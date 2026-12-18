package net.latrox.reforging.resourcecompat.loot;

import static net.latrox.reforging.resourcecompat.loot.AdditionalLootDrops.load;
import static net.latrox.reforging.resourcecompat.loot.AdditionalLootDrops.optional;
import static net.latrox.reforging.resourcecompat.loot.AdditionalLootDrops.read;
import static net.latrox.reforging.resourcecompat.loot.BlockLootChanges.terms;

import com.yanny.aci.tooltip.TooltipBuilder;
import com.yanny.ali.api.IOperation;
import com.yanny.ali.api.IServerUtils;
import com.yanny.ali.plugin.common.NodeUtils;
import com.yanny.ali.plugin.common.nodes.GroupNode;
import com.yanny.ali.plugin.common.nodes.ItemNode;
import com.yanny.ali.plugin.glm.IGlobalLootModifierPlugin.IRegistry;
import com.yanny.ali.plugin.server.LootCount;
import com.yanny.ali.plugin.server.TooltipUtils;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.function.Supplier;
import net.minecraft.advancements.criterion.BlockPredicate;
import net.minecraft.advancements.criterion.LocationPredicate;
import net.minecraft.advancements.criterion.StatePropertiesPredicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.level.storage.loot.predicates.AnyOfCondition;
import net.minecraft.world.level.storage.loot.predicates.LocationCheck;
import net.minecraft.world.level.storage.loot.predicates.LootItemBlockStatePropertyCondition;
import net.minecraft.world.level.storage.loot.predicates.LootItemCondition;
import net.neoforged.neoforge.common.Tags;
import net.neoforged.neoforge.common.loot.LootModifier;

/** Forbidden Arcanus copies already generated stacks. One modifier roll applies to the complete result. */
final class BlockCopies {
    private static final String ROOT = "com.stal111.forbidden_arcanus.";
    private static final String EXCLUDED = "MAGICAL_FARMLAND_BLACKLISTED";

    private BlockCopies() {}

    static void register(IRegistry registry) {
        optional(registry, ROOT + "common.loot.BlacksmithGavelLootModifier",
                "0ea14640666ec09c2ad4c7403fa9ad98571daccd7c5523d44ed8df6ad775cebf", BlockCopies::gavel);
        optional(registry, ROOT + "common.loot.MagicalFarmlandLootModifier",
                "607802b761c7712ea70548f8bcdb182c37dbf0368295ab4021fc78a21b986e83", BlockCopies::farmland);
    }

    private static void gavel(IRegistry registry, Class<? extends LootModifier> type)
            throws ReflectiveOperationException {
        var excluded = load(ROOT + "util.ModTags$Blocks").getField("BLACKSMITH_GAVEL_UNAFFECTED");
        registry.registerGlobalLootModifier(type, (utils, mod) -> {
            TagKey<Block> blocked = tag(excluded);
            return Optional.of(new BlockLootChanges.Blocks(
                    b -> b.defaultBlockState().is(Tags.Blocks.ORES) && !b.defaultBlockState().is(blocked),
                    terms(mod), conditions -> List.of(copy(utils, stack -> true, conditions,
                            "One Blacksmith Gavel roll copies the entire set of ore drops."))));
        });
    }

    private static void farmland(IRegistry registry, Class<? extends LootModifier> type)
            throws ReflectiveOperationException {
        var blockedBlocks = load(ROOT + "util.ModTags$Blocks").getField(EXCLUDED);
        var blockedItems = load(ROOT + "util.ModTags$Items").getField(EXCLUDED);
        var soil = load(ROOT + "core.init.ModBlocks").getField("MAGICAL_FARMLAND");
        registry.registerGlobalLootModifier(type, (utils, mod) -> {
            TagKey<Block> blocked = tag(blockedBlocks);
            TagKey<Item> excluded = tag(blockedItems);
            Block farmland = (Block) ((Supplier<?>) read(soil, null)).get();
            var checks = new ArrayList<>(terms(mod));
            checks.add(LocationCheck.checkLocation(LocationPredicate.Builder.location().setBlock(
                    BlockPredicate.Builder.block().of(BuiltInRegistries.BLOCK, farmland)), BlockPos.ZERO.below()).build());
            return Optional.of(new BlockLootChanges.Blocks(
                    b -> b.defaultBlockState().is(BlockTags.CROPS) && !b.defaultBlockState().is(blocked),
                    checks, true, conditions -> List.of(copy(utils, stack -> !stack.is(excluded), conditions,
                            "Magical Farmland directly below the crop copies each eligible harvest stack."))));
        });
    }

    @SuppressWarnings("unchecked")
    private static <T> TagKey<T> tag(Field key) {
        return (TagKey<T>) read(key, null);
    }

    /** Use a compact age test only when it matches the crop's own predicate on every possible state. */
    static LootItemCondition.Builder mature(Block block) {
        if (!(block instanceof CropBlock crop)) return LootItemBlockStatePropertyCondition.hasBlockStateProperties(block);
        var states = crop.getStateDefinition().getPossibleStates();
        int max = crop.getMaxAge();
        for (var key : crop.defaultBlockState().getProperties()) {
            if (key instanceof IntegerProperty age
                    && states.stream().allMatch(s -> crop.isMaxAge(s) == (s.getValue(age) == max))) {
                return LootItemBlockStatePropertyCondition.hasBlockStateProperties(crop)
                        .setProperties(StatePropertiesPredicate.Builder.properties().hasProperty(age, max));
            }
        }
        var allowed = states.stream().filter(crop::isMaxAge).map(BlockCopies::state)
                .toArray(LootItemCondition.Builder[]::new);
        return AnyOfCondition.anyOf(allowed);
    }

    private static LootItemCondition.Builder state(BlockState state) {
        var properties = StatePropertiesPredicate.Builder.properties();
        for (var key : state.getProperties()) properties.hasProperty(key, value(state, key));
        return LootItemBlockStatePropertyCondition.hasBlockStateProperties(state.getBlock()).setProperties(properties);
    }

    private static <T extends Comparable<T>> String value(BlockState state, Property<T> key) {
        return key.getName(state.getValue(key));
    }

    private static IOperation copy(IServerUtils utils, Predicate<ItemStack> eligible,
                                   List<LootItemCondition> conditions, String note) {
        return new IOperation.ReplaceOperation(eligible, node -> {
            if (!(node instanceof ItemNode item) || !item.getItems().stream().allMatch(eligible)) return List.of(node);
            var all = new ArrayList<>(item.getConditions());
            all.addAll(conditions);
            var chance = NodeUtils.getChance(utils, all, item.getChance());
            var tooltip = TooltipUtils.getTooltip(utils, 0, chance, LootCount.of(item.getCount()),
                    NodeUtils.getCountLimit(item.getItem()), item.getFunctions(), all);
            tooltip.add(TooltipBuilder.value(note));
            var extra = new ItemNode(item.getChance(), item.getCount(), item.getItem(),
                    tooltip.build(), item.getFunctions(), all);
            return List.of(new GroupNode(List.of(node, extra), TooltipBuilder.value(note).build()));
        });
    }
}
