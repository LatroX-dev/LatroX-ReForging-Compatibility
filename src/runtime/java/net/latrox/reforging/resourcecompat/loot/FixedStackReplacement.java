package net.latrox.reforging.resourcecompat.loot;

import static net.latrox.reforging.resourcecompat.loot.AdditionalLootDrops.field;
import static net.latrox.reforging.resourcecompat.loot.AdditionalLootDrops.read;

import com.yanny.aci.tooltip.TooltipBuilder;
import com.yanny.ali.api.IServerUtils;
import com.yanny.ali.api.IOperation;
import com.yanny.ali.plugin.common.nodes.ItemNode;
import com.yanny.ali.plugin.glm.IPageLootModifier;
import com.yanny.ali.plugin.glm.LootPage;
import com.yanny.ali.plugin.glm.Match;
import com.yanny.ali.plugin.glm.PageMatch;
import java.util.List;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.loot.LootPool;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.entries.LootItem;
import net.minecraft.world.level.storage.loot.entries.LootPoolSingletonContainer;
import net.minecraft.world.level.storage.loot.functions.ApplyExplosionDecay;

/** Describe unconditional item identity changes without rerolling counts or applying the actual GLM. */
record FixedStackReplacement(boolean active, Predicate<LootPage> mayApply, List<IOperation> changes) implements IPageLootModifier {
    private static final PageMatch ALL = new PageMatch(Match.YES, List.of());

    FixedStackReplacement(IServerUtils utils, boolean active, Predicate<ItemStack> eligible,
                          UnaryOperator<ItemStack> convert, String note) {
        this(active, candidates(utils, eligible), List.of(new IOperation.ReplaceOperation(eligible, node -> {
            // A whole tag is not interchangeable with one of its possible members.
            if (!(node instanceof ItemNode original)) return List.of(node);
            var stack = original.getItem().left().orElse(null);
            if (stack == null || !eligible.test(stack)) return List.of(node);
            var result = convert.apply(stack);
            if (result == stack) return List.of(node);
            var tooltip = TooltipBuilder.array(out -> out.add(original.getTooltip()).add(TooltipBuilder.value(note)));
            return List.of(new ItemNode(original.getChance(), original.getCount(), result, tooltip.build(),
                    original.getFunctions(), original.getConditions()));
        })));
    }

    // ALI treats a missing preview as a positive match for any bound modifier. Rule out
    // unrelated, plain block drops up front. Complex tables still go through ALI's own item filter.
    static Predicate<LootPage> candidates(IServerUtils utils, Predicate<ItemStack> eligible) {
        try {
            var pools = field(LootTable.class, "pools", List.class);
            var entries = field(LootPool.class, "entries", List.class);
            var output = field(LootItem.class, "item", Holder.class);
            var tableFunctions = field(LootTable.class, "functions", List.class);
            var poolFunctions = field(LootPool.class, "functions", List.class);
            var entryFunctions = field(LootPoolSingletonContainer.class, "functions", List.class);
            return page -> {
                if (page.blocks().isEmpty() || page.tableId() == null) return true;
                var tables = utils.getServerLevel().getServer().reloadableRegistries();
                var table = tables.getLootTable(ResourceKey.create(Registries.LOOT_TABLE, page.tableId()));
                if (table == LootTable.EMPTY || mayChangeItem(read(tableFunctions, table))) return true;
                for (Object pool : (List<?>) read(pools, table)) {
                    if (mayChangeItem(read(poolFunctions, pool))) return true;
                    for (Object entry : (List<?>) read(entries, pool)) {
                        if (!(entry instanceof LootItem) || mayChangeItem(read(entryFunctions, entry))) return true;
                        var item = (Holder<?>) read(output, entry);
                        if (!page.blocks().stream().anyMatch(b -> b.asItem() == item.value())) return true;
                        if (eligible.test(new ItemStack((net.minecraft.world.item.Item) item.value()))) return true;
                    }
                }
                return false;
            };
        } catch (NoSuchFieldException changedLayout) {
            // This optimization is optional. The operation itself checks every individual result.
            return page -> true;
        }
    }

    private static boolean mayChangeItem(Object functions) {
        for (Object function : (List<?>) functions) if (!(function instanceof ApplyExplosionDecay)) return true;
        return false;
    }

    @Override public PageMatch test(LootPage page) {
        return active && mayApply.test(page) ? ALL : PageMatch.NO;
    }

    @Override public List<IOperation> getOperations(LootPage page, PageMatch match) {
        return active && match.match() == Match.YES ? changes : List.of();
    }
}
