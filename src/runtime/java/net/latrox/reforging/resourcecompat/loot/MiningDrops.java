package net.latrox.reforging.resourcecompat.loot;

import static net.latrox.reforging.resourcecompat.loot.AdditionalLootDrops.*;
import static net.latrox.reforging.resourcecompat.loot.BlockLootChanges.terms;

import com.yanny.aci.api.NumberExpr;
import com.yanny.ali.api.IOperation;
import com.yanny.ali.plugin.glm.IGlobalLootModifierPlugin.IRegistry;
import com.yanny.ali.plugin.glm.IPageLootModifier;
import com.yanny.ali.plugin.glm.LootPage;
import com.yanny.ali.plugin.glm.Match;
import com.yanny.ali.plugin.glm.PageMatch;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ItemStackTemplate;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.loot.predicates.LootItemCondition;
import net.neoforged.neoforge.common.loot.LootModifier;

/** Query current Ex Deorum recipes, preserving ordinary loot for nonmatching tools. */
final class MiningDrops {
    private static final String RECIPES = "thedarkcolour.exdeorum.recipe.";

    private MiningDrops() {}

    static void register(IRegistry registry) {
        optional(registry, "thedarkcolour.exdeorum.loot.HammerLootModifier",
                "79377ba9ba3f2bc0b41a803e09d4deee204e0eabae6ebdb0de4fdae6c6765f02", MiningDrops::hammer);
        optional(registry, "thedarkcolour.exdeorum.loot.CompressedHammerLootModifier",
                "5f4fa27b297859799ad51936b5829136893818e46ba675808347ea04eb1eea68", MiningDrops::compressed);
        optional(registry, "thedarkcolour.exdeorum.loot.CrookLootModifier",
                "38a942e503b758b5c2f61f23b01f01d0a3b13c6e55fcf68c38a7f0aaf530bfd8", MiningDrops::crook);
    }

    private static void hammer(IRegistry registry, Class<? extends LootModifier> type)
            throws ReflectiveOperationException {
        installHammer(registry, type, "getHammerRecipe", "Hammer");
    }

    private static void compressed(IRegistry registry, Class<? extends LootModifier> type)
            throws ReflectiveOperationException {
        installHammer(registry, type, "getCompressedHammerRecipe", "Compressed Hammer");
    }

    private static void installHammer(IRegistry registry, Class<? extends LootModifier> type,
                                      String lookup, String label) throws ReflectiveOperationException {
        var find = load(RECIPES + "RecipeUtil").getMethod(lookup, Item.class);
        var result = load(RECIPES + "ProbabilityRecipe").getField("result");
        registry.registerGlobalLootModifier(type, (utils, mod) -> Optional.of(new MiningPage(terms(mod), block -> {
            if (block.asItem() == Items.AIR) return List.of();
            var recipe = invoke(find, null, block.asItem());
            if (recipe == null) return List.of();
            var template = (ItemStackTemplate) read(result, recipe);
            // The GLM replaces the entire list exactly once. Replacing every leaf of the table
            // with a new stack would incorrectly multiply its yield on multi-drop blocks.
            String text = label + " on " + BuiltInRegistries.BLOCK.getKey(block)
                    + " replaces all normal drops with the recipe output " + BuiltInRegistries.ITEM.getKey(template.item().value())
                    + ". See the Ex Deorum recipe for the amount. Fortune restrictions apply.";
            return List.of(ContextualDrops.note(stack -> true, text));
        })));
    }

    private static void crook(IRegistry registry, Class<? extends LootModifier> type)
            throws ReflectiveOperationException {
        var find = load(RECIPES + "RecipeUtil").getMethod("getCrookRecipes", BlockState.class);
        var crook = load(RECIPES + "crook.CrookRecipe");
        var result = crook.getMethod("result");
        var chance = crook.getMethod("chance");
        registry.registerGlobalLootModifier(type, (utils, mod) -> Optional.of(new MiningPage(terms(mod), block -> {
            var state = block.defaultBlockState();
            var operations = new ArrayList<IOperation>();
            if (state.is(BlockTags.LEAVES)) {
                operations.add(ContextualDrops.note(stack -> true,
                        "A crook without Silk Touch rerolls leaf drops at least once. High Fortune adds rolls."));
            }
            // Recipes may depend on the precise state. Show the default state's rates and name
            // the restriction explicitly. No simulated loot contexts or calls to random sources.
            for (var entry : (List<?>) invoke(find, null, state)) {
                var template = (ItemStackTemplate) invoke(result, entry);
                float rate = (float) invoke(chance, entry);
                if (rate <= 0) continue;
                var stack = template.create();
                var drop = new Drop(stack, rate, NumberExpr.constant(stack.getCount()),
                        "Crook without Silk Touch on " + BuiltInRegistries.BLOCK.getKey(block)
                                + ". Per roll for the default block state. High Fortune adds rolls.");
                operations.add(drop.add(utils, terms(mod)));
            }
            return operations;
        })));
    }

    // Only attach a direct item estimate to an unambiguous single-block page.
    record MiningPage(List<LootItemCondition> terms, Function<Block,List<IOperation>> describe) implements IPageLootModifier {
        @Override public PageMatch test(LootPage page) {
            if (page.blocks().size() != 1 || terms.isEmpty()) return PageMatch.NO;
            return describe.apply(page.blocks().getFirst()).isEmpty() ? PageMatch.NO : new PageMatch(Match.YES, terms);
        }
        @Override public List<IOperation> getOperations(LootPage page, PageMatch match) {
            return match.match() == Match.YES && page.blocks().size() == 1
                    ? describe.apply(page.blocks().getFirst()) : List.of();
        }
    }
}
