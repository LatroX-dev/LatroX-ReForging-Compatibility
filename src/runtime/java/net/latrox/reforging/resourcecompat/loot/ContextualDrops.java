package net.latrox.reforging.resourcecompat.loot;

import static net.latrox.reforging.resourcecompat.loot.AdditionalLootDrops.*;
import static net.latrox.reforging.resourcecompat.loot.BlockLootChanges.terms;

import com.yanny.aci.api.NumberExpr;
import com.yanny.aci.tooltip.TooltipBuilder;
import com.yanny.ali.api.IOperation;
import com.yanny.ali.plugin.common.nodes.ItemNode;
import com.yanny.ali.plugin.glm.GlobalLootModifierUtils;
import com.yanny.ali.plugin.glm.IGlobalLootModifierPlugin.IRegistry;
import com.yanny.ali.plugin.glm.IPageLootModifier;
import com.yanny.ali.plugin.glm.LootPage;
import com.yanny.ali.plugin.glm.Match;
import com.yanny.ali.plugin.glm.PageMatch;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.function.Supplier;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.neoforged.neoforge.common.crafting.DataComponentIngredient;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemStackTemplate;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.TallGrassBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.common.loot.LootModifier;

/** Conditional sources and metadata. No world queries, loot rolls or mutation of original item stacks. */
public final class ContextualDrops {
    private ContextualDrops() {}

    public static void register(IRegistry registry) {
        optional(registry, "com.enderio.enderio.content.broken_spawner.BrokenSpawnerLootModifier",
                "31703340c75198afaf07589fe38bb7739bc6350ded8cd34df5bad44e691f7252", ContextualDrops::spawner);
        optional(registry, "com.pockyl.hextale.loot.RuneScrollLoot",
                "e05d2a72c5921bbe84785208d37e84080c9bd324b47ed1ff4e2dc9c5189af175", ContextualDrops::scrolls);
        optional(registry, "com.tiviacz.travelersbackpack.loot.HayBackpackLootModifier",
                "050498341963c27c26c00aeb5eadb9a9fa6d2245245d8be8a9e7987073f3fe9d", ContextualDrops::hay);
        optional(registry, "cy.jdkdigital.productivefarming.loot.CropTraitsLootModifier",
                "11e278c1f05eced85e50ccbd004c4f1c1611c0ca6d35b8619e255e8b467d9feb", ContextualDrops::crops);
        optional(registry, "cy.jdkdigital.productivelib.loot.ContainerContentsModifier",
                "6f6e24c16c770d74bd554836156c3a6155676b2b7d8897dea0b6b8ae0175382b", ContextualDrops::containers);
        optional(registry, "de.cadentem.quality_food.core.loot_modifiers.QualityLootModifier",
                "2791dcd001234aab557223af16b5ded0a89b6c8e9a461177bbe81ac9a1a733ce", ContextualDrops::quality);
        MiningDrops.register(registry);
    }

    static String percent(float chance) {
        return new BigDecimal(Float.toString(chance)).movePointRight(2).stripTrailingZeros().toPlainString() + "%";
    }

    static IOperation note(Predicate<ItemStack> accepts, String text) {
        return new IOperation.ReplaceOperation(accepts, node -> {
            if (!(node instanceof ItemNode original)
                    || !original.getItem().left().filter(accepts).isPresent()) return List.of(node);
            var info = TooltipBuilder.array(out -> out.add(original.getTooltip()).add(TooltipBuilder.value(text)));
            return List.of(new ItemNode(original.getChance(), original.getCount(), original.getItem(),
                    info.build(), original.getFunctions(), original.getConditions()));
        });
    }

    private static void spawner(IRegistry registry, Class<? extends LootModifier> type)
            throws ReflectiveOperationException {
        var config = load("com.enderio.enderio.config.base.BaseConfig").getField("COMMON");
        var blocks = config.getType().getField("BLOCKS");
        var chance = blocks.getType().getField("BROKEN_SPAWNER_DROP_CHANCE");
        registry.registerGlobalLootModifier(type, (utils, mod) -> {
            var setting = (Supplier<?>) read(chance, read(blocks, read(config, null)));
            var item = BuiltInRegistries.ITEM.getOptional(Identifier.parse("enderio:broken_spawner"));
            if (item.isEmpty()) return Optional.empty();
            var parts = GlobalLootModifierUtils.getLootModifier(utils, mod, terms(mod), (page, conditions) -> {
                float rate = ((Number) setting.get()).floatValue();
                if (rate <= 0) return List.of();
                var result = new Drop(new ItemStack(item.get()), Math.min(rate, 1), NumberExpr.constant(1),
                        "Requires a spawner with a mob ID and a tool outside Ender IO's deny list. Inherits the mob.");
                return List.of(result.add(utils, conditions));
            });
            return Optional.of(new Filtered(page -> page.blocks().contains(Blocks.SPAWNER), parts));
        });
    }

    // Only the chapter roll can result in no item. Stars affect the scroll's data, not its quantity.
    static float scrollRate(float rate, List<?> weights, List<Integer> available) {
        if (weights.size() != 3 || available.size() != 3 || !(rate > 0 && rate <= 1)) return 0;
        long all = 0, found = 0;
        for (int i = 0; i < 3; i++) {
            if (!(weights.get(i) instanceof Integer weight) || weight < 0) return 0;
            all += weight;
            if (available.get(i) > 0) found += weight;
        }
        return all == 0 || all > Integer.MAX_VALUE ? 0 : (float) ((double) rate * found / all);
    }

    private static void scrolls(IRegistry registry, Class<? extends LootModifier> type)
            throws ReflectiveOperationException {
        var tables = field(type, "tables", List.class);
        var chance = field(type, "chance", float.class);
        var chapters = field(type, "chapters", List.class);
        var stars = field(type, "stars", List.class);
        var findable = load("com.pockyl.hextale.research.ResearchBook").getMethod("findable", int.class);
        registry.registerGlobalLootModifier(type, (utils, mod) -> {
            var ids = Set.copyOf((List<?>) read(tables, mod));
            var weights = (List<?>) read(chapters, mod);
            var available = new ArrayList<Integer>();
            for (int i = 1; i <= 3; i++) available.add(((List<?>) invoke(findable, null, i)).size());
            float rate = scrollRate((float) read(chance, mod), weights, available);
            var item = BuiltInRegistries.ITEM.getOptional(Identifier.parse("hextale:rune_scroll"));
            if (item.isEmpty() || rate == 0) return Optional.empty();
            var result = new Drop(new ItemStack(item.get()), rate, NumberExpr.constant(1),
                    "One random rune. Chapter weights " + weights + ", available runes " + available
                            + ", star weights " + read(stars, mod) + ".");
            var parts = GlobalLootModifierUtils.getLootModifier(utils, mod, terms(mod),
                    (page, conditions) -> List.of(result.add(utils, conditions)));
            return Optional.of(new Filtered(page -> page.tableId() != null && ids.contains(page.tableId()), parts));
        });
    }

    record Filtered(Predicate<LootPage> accepts, IPageLootModifier delegate) implements IPageLootModifier {
        @Override public PageMatch test(LootPage page) {
            if (!accepts.test(page)) return PageMatch.NO;
            var match = delegate.test(page);
            return match.match() == Match.UNKNOWN ? new PageMatch(Match.YES, match.unexplained()) : match;
        }

        @Override public List<IOperation> getOperations(LootPage page, PageMatch match) {
            return match.match() == Match.YES && accepts.test(page) ? delegate.getOperations(page, match) : List.of();
        }
    }

    private static void hay(IRegistry registry, Class<? extends LootModifier> type)
            throws ReflectiveOperationException {
        var items = field(type, "possibleCropItems", List.class);
        var chance = field(type, "cropFromGrassChance", float.class);
        var multiplierChance = field(type, "multiplierChance", float.class);
        var multiplierAmount = field(type, "multiplierAmount", int.class);
        registry.registerGlobalLootModifier(type, (utils, mod) -> {
            if (!terms(mod).isEmpty()) return Optional.empty();
            var choices = (List<?>) read(items, mod);
            var rate = (float) read(chance, mod);
            var bonus = (float) read(multiplierChance, mod);
            var factor = (int) read(multiplierAmount, mod);
            String crops = choices.stream().map(i -> BuiltInRegistries.ITEM.getKey((Item) i).toString()).toList().toString();
            return Optional.of(new IPageLootModifier() {
                @Override public PageMatch test(LootPage page) {
                    if (page.blocks().size() != 1) return PageMatch.NO;
                    var block = page.blocks().getFirst();
                    if (block instanceof TallGrassBlock && rate > 0 && !choices.isEmpty()
                            || block instanceof CropBlock && block.defaultBlockState().hasProperty(CropBlock.AGE)
                                && bonus > 0 && factor != 1) return new PageMatch(Match.YES, List.of());
                    return PageMatch.NO;
                }

                @Override public List<IOperation> getOperations(LootPage page, PageMatch match) {
                    if (match.match() != Match.YES || test(page).match() != Match.YES) return List.of();
                    String effect = page.blocks().getFirst() instanceof TallGrassBlock
                            ? percent(rate) + " chance for one additional item chosen uniformly from " + crops + "."
                            : "At crop age 7 each stack has " + percent(bonus) + " chance to be multiplied by " + factor + ".";
                    return List.of(note(stack -> true, "Only with the Hay Backpack ability. " + effect));
                }
            });
        });
    }

    private static void crops(IRegistry registry, Class<? extends LootModifier> type)
            throws ReflectiveOperationException {
        var stats = load("cy.jdkdigital.productivefarming.util.ExternalCropStats");
        var enabled = stats.getMethod("isEnabled");
        var eligible = stats.getMethod("isEligible", BlockState.class);
        registry.registerGlobalLootModifier(type, (utils, mod) -> {
            if (!terms(mod).isEmpty()) return Optional.empty();
            boolean active = (boolean) invoke(enabled, null);
            return Optional.of(new BlockLootChanges.Blocks(b -> active && b instanceof CropBlock
                    && (boolean) invoke(eligible, null, b.defaultBlockState()), List.of(), conditions ->
                    List.of(note(stack -> true,
                            "Productive Farming adds the crop's yield bonus to non-seed stacks. Eligible seeds inherit traits. Mutations may add drops."))));
        });
    }

    static boolean qualityTable(Identifier table) {
        return table != null && !table.getPath().startsWith("entities")
                && !table.equals(Identifier.withDefaultNamespace("gameplay/fishing"));
    }

    private static void quality(IRegistry registry, Class<? extends LootModifier> type)
            throws ReflectiveOperationException {
        var valid = load("de.cadentem.quality_food.util.Utils").getMethod("isValidItem", ItemStack.class);
        var maximum = load("de.cadentem.quality_food.config.ServerConfig").getField("MAX_NATURAL_LOOT_QUALITY_LEVEL");
        registry.registerGlobalLootModifier(type, (utils, mod) -> {
            if (!terms(mod).isEmpty()) return Optional.empty();
            var cap = ((Supplier<?>) read(maximum, null)).get();
            Predicate<ItemStack> eligible = stack -> (boolean) invoke(valid, null, stack);
            var candidates = FixedStackReplacement.candidates(utils, eligible);
            return Optional.of(new IPageLootModifier() {
                @Override public PageMatch test(LootPage page) {
                    return qualityTable(page.tableId()) && candidates.test(page) ? new PageMatch(Match.YES, List.of()) : PageMatch.NO;
                }

                @Override public List<IOperation> getOperations(LootPage page, PageMatch match) {
                    if (match.match() != Match.YES || !qualityTable(page.tableId())) return List.of();
                    return List.of(note(eligible, page.blocks().isEmpty()
                            ? "Quality Food can roll natural loot quality up to level " + cap + "."
                            : "Quality Food checks harvest quality at the block, including the soil below it."));
                }
            });
        });
    }

    private static void containers(IRegistry registry, Class<? extends LootModifier> type)
            throws ReflectiveOperationException {
        var target = field(type, "target", ItemStackTemplate.class);
        var addition = field(type, "addition", Ingredient.class);
        var chance = field(type, "chance", float.class);
        registry.registerGlobalLootModifier(type, (utils, mod) -> {
            var item = ((ItemStackTemplate) read(target, mod)).item().value();
            var ingredient = (Ingredient) read(addition, mod);
            var variants = ingredient.isCustom() ? ingredient.getCustomIngredient().items() : ingredient.getValues().stream();
            // The active library applies a component patch only for DataComponentIngredient.
            // Reconstruct a fresh preview to preserve spawn egg variants without touching live loot.
            var outputs = variants.map(holder -> {
                var preview = new ItemStack(holder);
                if (ingredient.getCustomIngredient() instanceof DataComponentIngredient data) {
                    preview.applyComponents(data.components());
                }
                var entity = preview.get(DataComponents.ENTITY_DATA);
                String variant = entity == null ? "" : entity.copyTagWithoutId().getStringOr("type", "");
                return BuiltInRegistries.ITEM.getKey(holder.value()).toString()
                        + (variant.isEmpty() ? "" : " (" + variant + ")");
            }).toList();
            float rate = (float) read(chance, mod);
            return Optional.of(GlobalLootModifierUtils.getLootModifier(utils, mod, terms(mod), (page, conditions) ->
                    List.of(note(stack -> stack.is(item), "If this stack has container contents, "
                            + percent(rate) + " chance to add one of each inside " + outputs + "."))));
        });
    }
}
