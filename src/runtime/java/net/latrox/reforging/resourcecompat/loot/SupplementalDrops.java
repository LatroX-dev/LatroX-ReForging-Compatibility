package net.latrox.reforging.resourcecompat.loot;

import static net.latrox.reforging.resourcecompat.loot.AdditionalLootDrops.*;
import static net.latrox.reforging.resourcecompat.loot.BlockLootChanges.terms;
import static net.latrox.reforging.resourcecompat.loot.ContextualDrops.note;
import static net.latrox.reforging.resourcecompat.loot.ContextualDrops.percent;

import com.yanny.aci.api.NumberExpr;
import com.yanny.aci.tooltip.TooltipBuilder;
import com.yanny.ali.api.IOperation;
import com.yanny.ali.api.IServerUtils;
import com.yanny.ali.plugin.common.NodeUtils;
import com.yanny.ali.plugin.common.nodes.DynamicNode;
import com.yanny.ali.plugin.glm.GlobalLootModifierUtils;
import com.yanny.ali.plugin.glm.IGlobalLootModifierPlugin.IRegistry;
import com.yanny.ali.plugin.glm.IPageLootModifier;
import com.yanny.ali.plugin.glm.LootPage;
import com.yanny.ali.plugin.glm.Match;
import com.yanny.ali.plugin.glm.PageMatch;
import com.yanny.ali.plugin.server.TooltipUtils;
import java.util.ArrayList;
import java.util.List;
import java.util.HashSet;
import java.util.Set;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.loot.predicates.LootItemCondition;
import net.neoforged.neoforge.common.crafting.DataComponentIngredient;
import net.neoforged.neoforge.common.loot.AddTableLootModifier;
import net.neoforged.neoforge.common.loot.LootModifier;

/** Read-only descriptions of conditional table rolls, filtered imports and drop transformations. */
public final class SupplementalDrops {
    private SupplementalDrops() {}

    public static void register(IRegistry registry) {
        optional(registry, "net.blay09.mods.balm.neoforge.world.level.storage.loot.internal.NeoForgeBalmLootModifier",
                "5a7d36dd770619af63ef21efa3f24553b3232184a8838aee20219947bb4366df", SupplementalDrops::farmland);
        optional(registry, "com.stal111.forbidden_arcanus.common.loot.FieryLootModifier",
                "80609d4ee33395949c3d09507700c2fe54aa656b32ba293b6fcfcdaaecf6c566", SupplementalDrops::fiery);
        optional(registry, "artifacts.neoforge.loot.ReplaceWithTableLootModifier",
                "074c6879bd6f1cb208074ff602ebc847c868baf19074df8924d2bd4756fa7e7a", SupplementalDrops::artifacts);
        optional(registry, "cy.jdkdigital.productivelib.loot.IngredientModifier",
                "a67f0aecd22947082c1eaf5555663a12a615c2c5a71e3e00caabaffa504a3b2c", SupplementalDrops::ingredients);
        optional(registry, "com.forsakenrelics.RelicLoot",
                "1e5fec4dfc3a705c9ba8f797ba6780562eba7440e4f322eaf2dbf0a105441c56", SupplementalDrops::relics);
        optional(registry, "com.telepathicgrunt.repurposedstructures.misc.neoforge.lootmanager.StructureModdedLootImporterApplier",
                "ca211a6312da6b028fef49d837c38d5f6984561fdd73f5b564de7993c52b0cb2", SupplementalDrops::structures);
        optional(registry, "com.itsfadedmaybe.biomepalette.loot.TintedDropModifier",
                "ede014c319f6fa6a6bd5a9b9077047caec89ed035b005cc3c8fec74a1dfd8011", SupplementalDrops::tint);
        optional(registry, "dev.shadowsoffire.apotheosis.loot.modifiers.AffixHookLootModifier",
                "482368b58e45308e5f43a1db5ed0eabe3886bd02f9537df01904d221491861f7", SupplementalDrops::hook);
        optional(registry, "dev.shadowsoffire.apotheosis.loot.modifiers.AffixConvertLootModifier",
                "d8cd11f163cd160a79e5d0c1d2f5f0146bb7763af1d07f2a08531a78f93a0960", SupplementalDrops::apotheosis);
        optional(registry, "dev.shadowsoffire.apotheosis.loot.modifiers.GemLootModifier",
                "1df07e336071ef457f075566db3538a5e4ac74b374c1c1ba1175d4101bd8a1f8", SupplementalDrops::apotheosis);
        optional(registry, "dev.shadowsoffire.apotheosis.loot.modifiers.AffixLootModifier",
                "bb37ac81f21546ba1405c7de1a2f939f49e770a59dd4c5a3761e42897cb4118b", SupplementalDrops::apotheosis);
    }

    static boolean chest(Identifier id) {
        return id != null && id.getPath().startsWith("chests/");
    }

    static boolean valid(float rate) {
        return rate > 0 && rate <= 1;
    }

    private static IOperation roll(IServerUtils utils, List<LootItemCondition> terms, float rate, String label, String detail) {
        var chance = NodeUtils.getChance(utils, terms, rate);
        var tooltip = TooltipUtils.getDynamicTooltip(utils, 0, chance, List.of(), terms);
        tooltip.add(TooltipBuilder.value(label));
        tooltip.add(TooltipBuilder.value(detail));
        var node = new DynamicNode(NodeUtils.toFloat(chance.value()), tooltip.build());
        return new IOperation.AddOperation(stack -> true, node);
    }

    record Pages(Predicate<LootPage> applies, Function<LootPage, List<IOperation>> changed) implements IPageLootModifier {
        @Override public PageMatch test(LootPage page) {
            return applies.test(page) ? new PageMatch(Match.YES, List.of()) : PageMatch.NO;
        }
        @Override public List<IOperation> getOperations(LootPage page, PageMatch match) {
            return match.match() == Match.YES && applies.test(page) ? changed.apply(page) : List.of();
        }
    }

    private static void relics(IRegistry registry, Class<? extends LootModifier> type) {
        registry.registerGlobalLootModifier(type, (utils, mod) -> {
            if (!terms(mod).isEmpty()) return Optional.empty();
            return Optional.of(new Pages(p -> chest(p.tableId()), p -> List.of(roll(utils, List.of(), .12f,
                    "Forsaken Relics checks for one relic at the chest location.",
                    "Requires a matching table, dimension and biome. Eligible relics use weighted selection."))));
        });
    }

    private static void artifacts(IRegistry registry, Class<? extends LootModifier> type) {
        if (!AddTableLootModifier.class.isAssignableFrom(type)) return;
        registry.registerGlobalLootModifier(type, (utils, mod) -> {
            var target = ((AddTableLootModifier) mod).table().identifier();
            return Optional.of(GlobalLootModifierUtils.getLootModifier(utils, mod, terms(mod), (page, conditions) ->
                    List.of(note(stack -> true, "Artifacts can replace this entire roll with " + target
                            + " at the configured archaeology chance."))));
        });
    }

    private static void ingredients(IRegistry registry, Class<? extends LootModifier> type)
            throws ReflectiveOperationException {
        var add = field(type, "addition", Ingredient.class);
        var chance = field(type, "chance", float.class);
        var replace = field(type, "replace", boolean.class);
        registry.registerGlobalLootModifier(type, (utils, mod) -> {
            var ingredient = (Ingredient) read(add, mod);
            var variants = ingredient.isCustom() ? ingredient.getCustomIngredient().items() : ingredient.getValues().stream();
            var previews = variants.map(holder -> {
                var stack = new ItemStack(holder);
                if (ingredient.getCustomIngredient() instanceof DataComponentIngredient data) stack.applyComponents(data.components());
                return stack;
            }).toList();
            float rate = (float) read(chance, mod);
            boolean replacing = (boolean) read(replace, mod);
            if (!valid(rate) || previews.isEmpty()) return Optional.empty();
            return Optional.of(GlobalLootModifierUtils.getLootModifier(utils, mod, terms(mod), (page, conditions) -> {
                List<IOperation> changes = new ArrayList<>();
                for (var preview : previews) {
                    var entity = preview.get(DataComponents.ENTITY_DATA);
                    String variant = entity == null ? "" : entity.copyTagWithoutId().getStringOr("type", "");
                    String description = (replacing ? "Replaces the first stack if present. " : "Additional drop. ")
                            + (previews.size() > 1 ? "All ingredient variants share one roll. " : "") + variant;
                    changes.add(new Drop(preview, rate, NumberExpr.constant(1), description).add(utils, conditions));
                }
                return changes;
            }));
        });
    }

    static boolean acceptsTable(Identifier table, boolean checkNamespace, Set<?> blocked) {
        return table != null && (!checkNamespace || "repurposed_structures".equals(table.getNamespace()))
                && !blocked.contains(table);
    }

    private static void structures(IRegistry registry, Class<? extends LootModifier> type)
            throws ReflectiveOperationException {
        String check = "com.telepathicgrunt.repurposedstructures.misc.neoforge.lootmanager.DetectRSLootTables";
        if (!ContextualEntries.matches(check, "8925144f6d760875d8d8254c04dedd58a078a0ff3fd9ccc300eeace1e6e5476d")) return;
        var condition = load(check);
        var excluded = field(condition, "blacklistedLootTableIds", HashSet.class);
        var source = load("com.telepathicgrunt.repurposedstructures.misc.lootmanager.StructureModdedLootImporter");
        var blacklist = source.getMethod("isInBlacklist", ResourceKey.class);
        var mappings = source.getField("TABLE_IMPORTS");
        var enabled = load("com.telepathicgrunt.repurposedstructures.configs.neoforge.RSModdedLootConfig")
                .getField("importModdedItems");
        registry.registerGlobalLootModifier(type, (utils, mod) -> {
            if (!Boolean.TRUE.equals(((Supplier<?>) read(enabled, null)).get())) return Optional.empty();
            // The data pack checks the namespace and an ID list before the importer's own config blacklist.
            var filters = terms(mod);
            Set<Object> blocked = new HashSet<>();
            for (var term : filters) {
                if (term.getClass() != condition) return Optional.empty();
                blocked.addAll((Set<?>) read(excluded, term));
            }
            var imports = (Map<?, ?>) read(mappings, null);
            Function<LootPage, ResourceKey<?>> target = p -> {
                if (!acceptsTable(p.tableId(), !filters.isEmpty(), blocked)) return null;
                var key = ResourceKey.create(Registries.LOOT_TABLE, p.tableId());
                var value = imports.get(key);
                return value instanceof ResourceKey<?> table && !(boolean) invoke(blacklist, null, key) ? table : null;
            };
            return Optional.of(new Pages(p -> target.apply(p) != null, p -> List.of(note(stack -> true,
                    "Repurposed Structures can also import eligible modded loot from " + target.apply(p).identifier()
                            + ". Import filters apply."))));
        });
    }

    private static void tint(IRegistry registry, Class<? extends LootModifier> type)
            throws ReflectiveOperationException {
        var allowed = load("com.itsfadedmaybe.biomepalette.tint.TintableBlocks")
                .getMethod("canTint", BlockState.class, UUID.class);
        registry.registerGlobalLootModifier(type, (utils, mod) -> {
            if (!terms(mod).isEmpty()) return Optional.empty();
            return Optional.of(new Pages(p -> p.blocks().size() == 1
                    && (boolean) invoke(allowed, null, p.blocks().getFirst().defaultBlockState(), null),
                    p -> List.of(note(stack -> stack.is(p.blocks().getFirst().asItem()),
                            "If tinted with Biome Palette, this block drops with its saved biome tint and blend."))));
        });
    }

    private static void fiery(IRegistry registry, Class<? extends LootModifier> type) {
        registry.registerGlobalLootModifier(type, (utils, mod) -> {
            var level = utils.getServerLevel();
            Predicate<ItemStack> smeltable = stack -> !stack.isEmpty() && level.getServer().getRecipeManager()
                    .getRecipeFor(RecipeType.SMELTING, new SingleRecipeInput(stack), level).isPresent();
            var candidates = FixedStackReplacement.candidates(utils, smeltable);
            return Optional.of(new ContextualDrops.Filtered(p -> !p.blocks().isEmpty() && candidates.test(p),
                    GlobalLootModifierUtils.getLootModifier(utils, mod, terms(mod), (page, conditions) ->
                            List.of(note(smeltable, "The Fiery tool modifier smelts this drop using its furnace recipe.")))));
        });
    }

    private static void hook(IRegistry registry, Class<? extends LootModifier> type) {
        registry.registerGlobalLootModifier(type, (utils, mod) -> {
            if (!terms(mod).isEmpty()) return Optional.empty();
            // The common simple block drop is not an interesting override. Keep ALI's self-drop filtering.
            var complex = FixedStackReplacement.candidates(utils, ignored -> false);
            return Optional.of(new Pages(p -> !p.entityTypes().isEmpty() || !p.blocks().isEmpty() && complex.test(p),
                    p -> List.of(note(stack -> true, p.entityTypes().isEmpty()
                            ? "Apotheosis applies the tool's socketed gems, then its affixes, to this roll."
                            : "A living direct attacker's weapon gems and affixes may change the roll if no tool is supplied."))));
        });
    }

    record Rule(Predicate<Identifier> pattern, float rate) {}

    static float findRate(List<Rule> rules, Identifier id) {
        if (id == null) return 0;
        for (var entry : rules) {
            if (entry.pattern().test(id)) return valid(entry.rate()) ? entry.rate() : 0;
        }
        return 0;
    }

    private static void apotheosis(IRegistry registry, Class<? extends LootModifier> type)
            throws ReflectiveOperationException {
        boolean gem = type.getSimpleName().equals("GemLootModifier");
        boolean convert = type.getSimpleName().equals("AffixConvertLootModifier");
        var entries = field(type, "entries", List.class);
        var entry = load(type.getName() + (convert ? "$AffixConversionEntry" : gem ? "$GemTableEntry" : "$AffixTableEntry"));
        var pattern = entry.getMethod("pattern");
        var matches = pattern.getReturnType().getMethod("matches", Identifier.class);
        var chance = entry.getMethod("chance");
        var category = load("dev.shadowsoffire.apotheosis.loot.LootCategory");
        var forItem = category.getMethod("forItem", ItemStack.class);
        var none = category.getMethod("isNone");
        var affixes = load("dev.shadowsoffire.apotheosis.affix.AffixHelper").getMethod("getAffixes", ItemStack.class);
        Predicate<ItemStack> convertible = stack -> !(boolean) invoke(none, invoke(forItem, null, stack))
                && ((Map<?, ?>) invoke(affixes, null, stack)).isEmpty();
        registry.registerGlobalLootModifier(type, (utils, mod) -> {
            var rules = new ArrayList<Rule>();
            for (var record : (List<?>) read(entries, mod)) {
                Object matcher = invoke(pattern, record);
                rules.add(new Rule(id -> (boolean) invoke(matches, matcher, id), (float) invoke(chance, record)));
            }
            var conditions = terms(mod);
            if (convert && conditions.isEmpty()) {
                return Optional.of(new Pages(p -> findRate(rules, p.tableId()) > 0,
                        p -> List.of(note(convertible, "With a player present, each eligible item without affixes has a "
                                + percent(findRate(rules, p.tableId())) + " chance to gain Apotheosis affixes."))));
            }
            if (convert) return Optional.empty();
            String label = gem ? "Apotheosis gem" : "Apotheosis affix item";
            String context = "Requires a player. Selection uses tier, luck, dimension, biome and game stages.";
            if (conditions.isEmpty()) {
                return Optional.of(new Pages(p -> findRate(rules, p.tableId()) > 0, p ->
                        List.of(roll(utils, conditions, findRate(rules, p.tableId()), label, context))));
            }
            // Route the actual table and kill conditions through ALI. The entity filter prevents
            // an unqualified catch-all gem rule from indexing arbitrary non-entity tables.
            var nativeModifier = GlobalLootModifierUtils.getLootModifier(utils, mod, conditions, (p, rest) ->
                    List.of(roll(utils, rest, findRate(rules, p.tableId()), label, context)));
            return Optional.of(new ContextualDrops.Filtered(
                    p -> !p.entityTypes().isEmpty() && findRate(rules, p.tableId()) > 0, nativeModifier));
        });
    }

    static boolean bonusCandidate(Identifier id) {
        return !id.getPath().contains("seed");
    }

    private static void farmland(IRegistry registry, Class<? extends LootModifier> type)
            throws ReflectiveOperationException {
        String farming = "net.blay09.mods.farmingforblockheads.";
        String handler = farming + "loot.ModLootModifiers";
        if (!ContextualEntries.matches(handler, "ea7b58b326a018b29622721c35f3ddb0eaf3f542230bd7704515c5d6b683e897")
                || !ContextualEntries.matches(handler + "$1", "6306a8780a47594b34a12371894578d881dda531f0f6aaa61d654dd09879a0ea")) return;
        var source = load("net.blay09.mods.balm.Balm").getMethod("lootModifiers");
        var installed = load("net.blay09.mods.balm.world.level.storage.loot.internal.CommonBalmLootTables")
                .getField("lootModifiers");
        var config = load(farming + "FarmingForBlockheadsConfig");
        var active = config.getMethod("getActive");
        var bonus = field(config, "fertilizerBonusCropChance", double.class);
        registry.registerGlobalLootModifier(type, (utils, mod) -> {
            Object all = invoke(source, null);
            if (!installed.getDeclaringClass().isInstance(all) || !terms(mod).isEmpty()) return Optional.empty();
            var map = (Map<?, ?>) read(installed, all);
            Object rich = map.get(Identifier.parse("farmingforblockheads:rich_farmland"));
            if (rich == null || !rich.getClass().getName().equals(handler + "$1")) return Optional.empty();
            float chance = ((Number) read(bonus, invoke(active, null))).floatValue();
            if (!valid(chance)) return Optional.empty();
            Predicate<ItemStack> eligible = stack -> bonusCandidate(
                    net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem()));
            return Optional.of(new Pages(p -> p.blocks().size() == 1
                    && p.blocks().getFirst() instanceof net.minecraft.world.level.block.BonemealableBlock,
                    p -> List.of(note(eligible, "Rich Farmland gives a " + percent(chance)
                            + " chance to copy one non-seed stack per harvest."
                            + (p.blocks().getFirst() instanceof net.minecraft.world.level.block.CropBlock
                                    ? " Requires a fully grown crop." : "")))));
        });
    }
}
