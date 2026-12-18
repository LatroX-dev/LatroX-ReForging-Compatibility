package net.latrox.reforging.resourcecompat.loot;

import static net.latrox.reforging.resourcecompat.loot.AdditionalLootDrops.*;

import com.yanny.aci.api.NumberExpr;
import com.yanny.aci.tooltip.TooltipBuilder;
import com.yanny.ali.api.IDataNode;
import com.yanny.ali.api.IOperation;
import com.yanny.ali.api.IServerUtils;
import com.yanny.ali.neoforge.mixin.MixinLootModifier;
import com.yanny.ali.plugin.common.NodeUtils;
import com.yanny.ali.plugin.common.nodes.ItemNode;
import com.yanny.ali.plugin.common.nodes.LootPoolNode;
import com.yanny.ali.plugin.common.nodes.ModifiedNode;
import com.yanny.ali.plugin.glm.GlobalLootModifierUtils;
import com.yanny.ali.plugin.glm.IGlobalLootModifierPlugin.IRegistry;
import com.yanny.ali.plugin.glm.IPageLootModifier;
import com.yanny.ali.plugin.glm.LootPage;
import com.yanny.ali.plugin.glm.Match;
import com.yanny.ali.plugin.glm.PageMatch;
import com.yanny.ali.plugin.server.LootCount;
import com.yanny.ali.plugin.server.TooltipUtils;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.util.random.WeightedList;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.storage.loot.predicates.AllOfCondition;
import net.minecraft.world.level.storage.loot.predicates.AnyOfCondition;
import net.minecraft.world.level.storage.loot.predicates.InvertedLootItemCondition;
import net.minecraft.world.level.storage.loot.predicates.LootItemBlockStatePropertyCondition;
import net.minecraft.world.level.storage.loot.predicates.LootItemCondition;
import net.neoforged.neoforge.common.loot.LootModifier;

/** Read-only descriptions of conditional post-processing, using ALI's own operation tree. */
final class BlockLootChanges {
    private BlockLootChanges() {}

    static void register(IRegistry registry) {
        BlockCopies.register(registry);
        optional(registry, "com.neolena.essenceindustry.compat.ae2.FlawlessBuddingDropsModifier",
                "ca7716bd75fba2a31c5cfb3744864af83efd55f1a23460e9ada60307dc9fef3f", BlockLootChanges::quartz);
        optional(registry, "vectorwing.farmersdelight.common.loot.modifier.ReplaceItemModifier",
                "fc5435dec802f04411a4451f1d1df4bdd809c865524a49c65c4af56e8cfff2ec", BlockLootChanges::slices);
        optional(registry, "com.buuz135.sushigocrafting.loot.SeedsLootModifier",
                "8d60112f6e41875011909436ec6005e675e981d88dccfadc1e7e0cfa7c6179e2", BlockLootChanges::grass);
        optional(registry, "com.catastrophe573.dimdungeons.utils.LootModifierNoDrops",
                "4c627eca3a73a393886c8f678aac00c1d53f7944bfac0700dec04f20ff68cfaf", BlockLootChanges::dungeons);
    }

    static List<LootItemCondition> terms(LootModifier mod) {
        return Arrays.asList(((MixinLootModifier) mod).getAliConditions());
    }

    private static void quartz(IRegistry registry, Class<? extends LootModifier> type)
            throws ReflectiveOperationException {
        var flawless = field(type, "FLAWLESS", Identifier.class);
        var flawed = field(type, "FLAWED", Identifier.class);
        registry.registerGlobalLootModifier(type, (utils, mod) -> {
            Identifier target = (Identifier) read(flawless, null);
            Identifier drop = (Identifier) read(flawed, null);
            var block = BuiltInRegistries.BLOCK.get(target).orElseThrow().value();
            var replacement = new ItemStack(block.asItem());
            return Optional.of(new Blocks(b -> b == block, terms(mod), conditions -> List.of(
                    new IOperation.ReplaceOperation(stack -> drop.equals(BuiltInRegistries.ITEM.getKey(stack.getItem())),
                            node -> {
                                if (!(node instanceof ItemNode item) || item.getItem().left().isEmpty()) return List.of(node);
                                var changed = inherited(utils, item, replacement, 1, conditions,
                                        "Replaces the flawed drop. The stack size stays the same.");
                                return choose(utils, item, changed, conditions);
                            }))));
        });
    }

    private static void slices(IRegistry registry, Class<? extends LootModifier> type)
            throws ReflectiveOperationException {
        var removed = field(type, "removedItem", Item.class);
        var added = field(type, "addedItem", Item.class);
        var count = field(type, "addedCount", int.class);
        registry.registerGlobalLootModifier(type, (utils, mod) -> {
            var input = (Item) read(removed, mod);
            var output = (Item) read(added, mod);
            int size = (int) read(count, mod);
            if (size <= 0 || size > new ItemStack(output).getMaxStackSize()) return Optional.empty();
            var result = new Drop(new ItemStack(output), 1, NumberExpr.constant(size), null);
            // The modifier adds one fixed stack, even when there was no original pumpkin.
            return Optional.of(GlobalLootModifierUtils.getLootModifier(utils, mod, terms(mod), (page, conditions) ->
                    List.of(new IOperation.RemoveOperation(stack -> stack.getItem() == input,
                                    node -> keepUnless(utils, node, conditions)),
                            result.add(utils, conditions))));
        });
    }

    private static void dungeons(IRegistry registry, Class<? extends LootModifier> type)
            throws ReflectiveOperationException {
        var config = load("com.catastrophe573.dimdungeons.DungeonConfig").getField("SERVER");
        var blacklist = config.getType().getField("blockDropBlacklist");
        registry.registerGlobalLootModifier(type, (utils, mod) -> {
            var blocked = Set.copyOf((List<?>) ((Supplier<?>) read(blacklist, read(config, null))).get());
            // Keep the live location predicate. A dungeon-only removal cannot hide Overworld drops.
            return Optional.of(new Blocks(b -> blocked.contains(BuiltInRegistries.BLOCK.getKey(b).toString()),
                    terms(mod), conditions -> List.of(new IOperation.RemoveOperation(stack -> true,
                            node -> keepUnless(utils, node, conditions)))));
        });
    }

    private static void grass(IRegistry registry, Class<? extends LootModifier> type)
            throws ReflectiveOperationException {
        var seeds = field(type, "seeds", WeightedList.class);
        registry.registerGlobalLootModifier(type, (utils, mod) -> {
            var entries = ((WeightedList<?>) read(seeds, mod)).unwrap();
            int total = entries.stream().mapToInt(e -> e.weight()).sum();
            if (total <= 0) return Optional.empty();
            return Optional.of(GlobalLootModifierUtils.getLootModifier(utils, mod, terms(mod), (page, conditions) ->
                    List.of(new IOperation.ReplaceOperation(stack -> stack.getItem() == Items.WHEAT_SEEDS, node -> {
                        if (!(node instanceof ItemNode item) || item.getItem().left().isEmpty()) return List.of(node);
                        List<IDataNode> alternatives = new ArrayList<>();
                        for (var entry : entries) {
                            if (entry.weight() <= 0) continue;
                            alternatives.add(inherited(utils, item, new ItemStack((Item) entry.value()),
                                    (float) entry.weight() / total, conditions,
                                    "One choice per wheat seed stack. Weight " + entry.weight() + " of " + total + "."));
                        }
                        var tooltip = TooltipBuilder.value("One seed type is drawn for the entire stack.").build();
                        return choose(utils, item, new LootPoolNode(alternatives, tooltip), conditions);
                    }))));
        });
    }

    /** The Java block test may select only some blocks sharing a table. Retain the restriction in that case. */
    record Blocks(Predicate<Block> eligible, List<LootItemCondition> terms, boolean mature,
                          Function<List<LootItemCondition>, List<IOperation>> changes) implements IPageLootModifier {
        Blocks(Predicate<Block> eligible, List<LootItemCondition> terms,
               Function<List<LootItemCondition>, List<IOperation>> changes) {
            this(eligible, terms, false, changes);
        }

        @Override public PageMatch test(LootPage page) {
            var matches = page.blocks().stream().filter(eligible).toList();
            if (matches.isEmpty()) return PageMatch.NO;
            if (matches.size() == page.blocks().size() && !mature) return new PageMatch(Match.YES, terms);
            var restricted = new ArrayList<>(terms);
            var allowed = matches.stream().map(b -> mature ? BlockCopies.mature(b)
                            : LootItemBlockStatePropertyCondition.hasBlockStateProperties(b))
                    .toArray(LootItemCondition.Builder[]::new);
            restricted.add(allowed.length == 1 ? allowed[0].build() : AnyOfCondition.anyOf(allowed).build());
            return new PageMatch(Match.YES, restricted);
        }

        @Override public List<IOperation> getOperations(LootPage page, PageMatch match) {
            return match.match() == Match.YES ? changes.apply(match.unexplained()) : List.of();
        }
    }

    private static List<IDataNode> choose(IServerUtils utils, ItemNode original, IDataNode changed,
                                          List<LootItemCondition> conditions) {
        if (conditions.isEmpty()) return List.of(changed);
        return List.of(new ModifiedNode(utils, keepUnless(utils, original, conditions), changed));
    }

    /** Preserve upstream quantities, notes and loot functions on the original branch. */
    private static IDataNode keepUnless(IServerUtils utils, IDataNode node, List<LootItemCondition> conditions) {
        if (conditions.isEmpty()) return null; // ALI RemoveOperation's unconditional deletion result.
        if (!(node instanceof ItemNode item)) return node;
        var inverse = new InvertedLootItemCondition(conditions.size() == 1
                ? conditions.getFirst() : AllOfCondition.allOf(conditions));
        var retained = new ArrayList<>(item.getConditions());
        retained.add(inverse);
        var tooltip = TooltipBuilder.array(out -> out.add(item.getTooltip()).add(utils.getConditionTooltip(utils, inverse)));
        return new ItemNode(item.getChance(), item.getCount(), item.getItem(), tooltip.build(),
                item.getFunctions(), retained);
    }

    /** ItemNode's chance is the base weight. Apply the item's predicates once when building its tooltip. */
    private static ItemNode inherited(IServerUtils utils, ItemNode original, ItemStack replacement, float fraction,
                                      List<LootItemCondition> conditions, String note) {
        var all = new ArrayList<>(original.getConditions());
        all.addAll(conditions);
        float rate = original.getChance() * fraction;
        var chance = NodeUtils.getChance(utils, all, rate);
        var amount = original.getCount();
        var tooltip = TooltipUtils.getTooltip(utils, 0, chance, LootCount.of(amount),
                NodeUtils.getCountLimit(replacement), original.getFunctions(), all);
        tooltip.add(TooltipBuilder.value(note));
        return new ItemNode(rate, amount, replacement.copy(), tooltip.build(), original.getFunctions(), all);
    }
}
