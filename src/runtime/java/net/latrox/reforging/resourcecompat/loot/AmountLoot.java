package net.latrox.reforging.resourcecompat.loot;

import static net.latrox.reforging.resourcecompat.loot.AdditionalLootDrops.*;

import com.yanny.aci.api.NumberExpr;
import com.yanny.aci.tooltip.TooltipBuilder;
import com.yanny.ali.api.IOperation;
import com.yanny.ali.plugin.common.NodeUtils;
import com.yanny.ali.plugin.common.nodes.ItemNode;
import com.yanny.ali.plugin.glm.IGlobalLootModifierPlugin.IRegistry;
import com.yanny.ali.plugin.glm.IPageLootModifier;
import com.yanny.ali.plugin.glm.LootPage;
import com.yanny.ali.plugin.glm.Match;
import com.yanny.ali.plugin.glm.PageMatch;
import com.yanny.ali.plugin.server.LootCount;
import com.yanny.ali.plugin.server.TooltipUtils;
import java.util.List;
import java.util.Optional;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.loot.predicates.AnyOfCondition;
import net.minecraft.world.level.storage.loot.predicates.CompositeLootItemCondition;
import net.minecraft.world.level.storage.loot.predicates.LootItemRandomChanceCondition;
import net.minecraft.world.level.storage.loot.providers.number.ConstantValue;

/** One component-bearing ingredient per resulting stack. The amount is not a stack count. */
final class AmountLoot {
    private static final String AMOUNT = "com.buuz135.sushigocrafting.item.AmountItem";

    private AmountLoot() {}

    static void register(IRegistry registry) {
        if (!ContextualEntries.matches(AMOUNT,
                "f4f24ae4c156ef7cf24c50d1879bb56e600e949e147b651cb4ac394df75d932e")) return;
        optional(registry, "com.buuz135.sushigocrafting.loot.ItemAmountLootModifier",
                "012412e6f95687b6150a16879fe706e9a919635c1ae925037c99b912a2e1469f", (out, type) -> {
            var amount = load(AMOUNT);
            var min = amount.getMethod("getMinAmount");
            var max = amount.getMethod("getMaxAmount");
            var cap = amount.getMethod("getMaxCombineAmount");
            var children = field(CompositeLootItemCondition.class, "terms", List.class);
            out.registerGlobalLootModifier(type, (utils, mod) -> {
                // In the reviewed pack the only condition is any_of(random_chance(1)).
                var conditions = BlockLootChanges.terms(mod);
                if (conditions.size() != 1 || !(conditions.getFirst() instanceof AnyOfCondition any)
                        || !(read(children, any) instanceof List<?> terms) || terms.size() != 1
                        || !(terms.getFirst() instanceof LootItemRandomChanceCondition roll)
                        || !(roll.chance() instanceof ConstantValue chance) || chance.value() != 1) {
                    return Optional.empty();
                }
                var operation = new IOperation.ReplaceOperation(stack -> amount.isInstance(stack.getItem()), node -> {
                    if (!(node instanceof ItemNode origin) || origin.getItem().left().isEmpty()) return List.of(node);
                    var item = origin.getItem().left().orElseThrow().getItem();
                    if (!amount.isInstance(item)) return List.of(node);
                    // The actual modifier invokes random(null, level). No Steady Hands player bonus.
                    var count = NumberExpr.constant(1);
                    var probability = NodeUtils.getChance(utils, origin.getConditions(), origin.getChance());
                    var tooltip = TooltipUtils.getTooltip(utils, 0, probability, LootCount.of(count), NodeUtils.getCountLimit(origin.getItem()),
                            origin.getFunctions(), origin.getConditions());
                    tooltip.add(TooltipBuilder.value(description((int) invoke(min, item), (int) invoke(max, item),
                            (int) invoke(cap, item))));
                    // Do not display a made-up fixed amount on the ingredient icon.
                    return List.of(new ItemNode(origin.getChance(), count, new ItemStack(item), tooltip.build(),
                            origin.getFunctions(), origin.getConditions()));
                });
                return Optional.of(new AmountPages(List.of(operation)));
            });
        });
    }

    static String description(int minimum, int exclusive, int cap) {
        int upper = exclusive - 1;
        String suffix = cap >= upper ? " of " + cap + "." : ", capped at " + cap + ".";
        return "One ingredient per stack. Uniform amount " + minimum + " to " + upper + suffix;
    }

    /** The Java modifier accepts every table, then restricts the result by item type. */
    private record AmountPages(List<IOperation> changes) implements IPageLootModifier {
        private static final PageMatch ALL = new PageMatch(Match.YES, List.of());
        @Override public PageMatch test(LootPage page) { return ALL; }
        @Override public List<IOperation> getOperations(LootPage page, PageMatch match) {
            return match.match() == Match.YES ? changes : List.of();
        }
    }
}
