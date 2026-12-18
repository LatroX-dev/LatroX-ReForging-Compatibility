package net.latrox.reforging.resourcecompat.loot;

import com.mojang.datafixers.util.Either;
import com.yanny.aci.api.NumberExpr;
import com.yanny.ali.api.IOperation;
import com.yanny.ali.api.IServerRegistry;
import com.yanny.ali.api.IServerUtils;
import com.yanny.ali.neoforge.mixin.MixinLootModifier;
import com.yanny.ali.plugin.common.NodeUtils;
import com.yanny.ali.plugin.common.nodes.ItemNode;
import com.yanny.ali.plugin.glm.GlobalLootModifierUtils;
import com.yanny.ali.plugin.glm.IGlobalLootModifierPlugin.IRegistry;
import com.yanny.ali.plugin.server.LootCount;
import com.yanny.ali.plugin.server.TooltipUtils;
import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;
import java.util.Map;
import java.util.Optional;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.TagKey;
import net.minecraft.world.Difficulty;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemStackTemplate;
import net.minecraft.world.item.enchantment.LevelBasedValue;
import net.minecraft.world.level.storage.loot.entries.LootPoolSingletonContainer;
import net.minecraft.world.level.storage.loot.predicates.LootItemCondition;
import net.minecraft.world.level.storage.loot.providers.number.NumberProvider;
import net.neoforged.neoforge.common.loot.LootModifier;

/** Read-only adapters for Advanced Loot Info. No table edits or simulated drops. */
public final class ReForgingLootAdapters {
    private static final String FRAMED = "io.github.xfacthd.framedblocks.common.data.loot.";
    private static final String FISH = "com.stevekung.fishofthieves.loot.function.";

    private ReForgingLootAdapters() {}

    // Only install an adapter when the optional class and all fields we consume are present.
    private static <T> void optional(String name, Class<T> base, Consumer<Class<? extends T>> register) {
        try {
            Class<?> type = Class.forName(name, false, ReForgingLootAdapters.class.getClassLoader());
            if (base.isAssignableFrom(type)) register.accept(type.asSubclass(base));
        } catch (ClassNotFoundException ignored) {
            // Optional mod not installed.
        }
    }

    private static Optional<Field> field(Class<?> owner, String name, Class<?> expected) {
        try {
            Field field = owner.getDeclaredField(name);
            if (field.getType() == expected && field.trySetAccessible()) return Optional.of(field);
        } catch (NoSuchFieldException ignored) {
            // A changed schema should retain ALI's own compatibility handling.
        }
        return Optional.empty();
    }

    private static Object read(Field field, Object value) {
        try {
            return field.get(value);
        } catch (IllegalAccessException ex) {
            throw new IllegalStateException("Cannot read " + field, ex);
        }
    }

    public static void registerEntries(IServerRegistry registry) {
        // Framed board faces use a nonempty six-bit mask. Layer counts are 1..8.
        // Each provider returns only the amount above the first item.
        optional(FRAMED + "BoardAdditionalItemCountNumberProvider", NumberProvider.class, type ->
                registry.registerNumberProvider(type, (u, n, notes) -> NumberExpr.range(0, 5)));
        optional(FRAMED + "LayeredCubeAdditionalItemCountNumberProvider", NumberProvider.class, type ->
                registry.registerNumberProvider(type, (u, n, notes) -> NumberExpr.range(0, 7)));
        optional("net.blay09.mods.farmingforblockheads.loot.ShipmentValueNumberProvider", NumberProvider.class, type ->
                field(type, "amount", LevelBasedValue.class).ifPresent(amount ->
                        registry.registerNumberProvider(type, (utils, provider, notes) ->
                                utils.convertLevelBasedValue(utils, (LevelBasedValue) read(amount, provider),
                                        NumberExpr.opaque("Shipment value")))));
        optional("com.leclowndu93150.thaumaturge.content.entity.loot.DifficultyValue", NumberProvider.class, type ->
                field(type, "values", Map.class).ifPresent(values -> field(type, "fallback", float.class)
                        .ifPresent(fallback -> registry.registerNumberProvider(type, (utils, provider, notes) -> {
                            Map<?, ?> map = (Map<?, ?>) read(values, provider);
                            Difficulty difficulty = utils.getServerLevel().getDifficulty();
                            Object value = map.get(difficulty);
                            return NumberExpr.constant((float) (value != null ? value : read(fallback, provider)));
                        }))));

        // Fish variants are chosen when the item drops. Show the real base item or tag,
        // keeping ALI's inherited conditions, stack functions and probability calculation.
        registerItem(registry, FISH + "FOTLootItem", Holder.class);
        registerItem(registry, "cy.jdkdigital.productivelib.loot.OptionalLootItem", Holder.class);
        registerItem(registry, "net.mehvahdjukaar.moonlight.core.loot.OptionalItemPoolEntry", Item.class);
        optional(FISH + "FOTTagEntry", LootPoolSingletonContainer.class, type ->
                field(type, "tag", TagKey.class).ifPresent(tag ->
                        registry.registerEntry(type, (utils, entry, weight, rolls, notes, functions, conditions) ->
                                NodeUtils.getItemNode(utils, entry, f -> Either.right(itemTag(read(tag, entry))),
                                        weight, rolls, notes, functions, conditions))));
    }

    @SuppressWarnings("unchecked")
    private static TagKey<Item> itemTag(Object tag) {
        return (TagKey<Item>) tag;
    }

    private static void registerItem(IServerRegistry registry, String name, Class<?> stored) {
        optional(name, LootPoolSingletonContainer.class, type ->
                field(type, "item", stored).ifPresent(field ->
                        registry.registerEntry(type, (utils, entry, weight, rolls, notes, functions, conditions) ->
                                NodeUtils.getItemNode(utils, entry, f -> {
                                    Object value = read(field, entry);
                                    if (value instanceof Holder<?> holder) value = holder.value();
                                    if (!(value instanceof Item item)) return Either.left(ItemStack.EMPTY);
                                    return Either.left(TooltipUtils.getItemStack(utils, item.getDefaultInstance(), f));
                                }, weight, rolls, notes, functions, conditions))));
    }

    public static void registerModifiers(IRegistry registry) {
        counted(registry, "com.klikli_dev.occultism.loot.AddItemModifier");
        counted(registry, "vectorwing.farmersdelight.common.loot.modifier.AddItemModifier");
        template(registry, "net.mehvahdjukaar.moonlight.core.misc.platform.ModLootModifiers$AddItemModifier", "addedItem");
        // Nautec and Starcatcher re-test every condition inside doApply after the
        // normal NeoForge LootModifier.apply check, including independent random rolls.
        optional("com.breakinblocks.nautec.loot.AddItemModifier", LootModifier.class, type ->
                field(type, "item", ItemStackTemplate.class).ifPresent(template ->
                        registry.registerGlobalLootModifier(type, (utils, mod) -> {
                            var stack = ((ItemStackTemplate) read(template, mod)).create();
                            return Optional.of(GlobalLootModifierUtils.getLootModifier(utils, mod, testedTwice(mod),
                                    (page, remaining) -> List.of(addItem(utils, stack, remaining, 1.0f))));
                        })));
        optional("com.wdiscute.starcatcher.datagen.DGSCLootModifiers$AddItemModifier", LootModifier.class, type ->
                field(type, "items", List.class).ifPresent(items ->
                        registry.registerGlobalLootModifier(type, (utils, mod) -> {
                            List<?> choices = (List<?>) read(items, mod);
                            if (choices.isEmpty() || !choices.stream().allMatch(Item.class::isInstance)) {
                                return Optional.empty();
                            }
                            return Optional.of(GlobalLootModifierUtils.getLootModifier(utils, mod, testedTwice(mod),
                                    (page, remaining) -> choices.stream().map(Item.class::cast)
                                            .map(item -> addItem(utils, item.getDefaultInstance(), remaining,
                                                    1.0f / choices.size())).toList()));
                        })));
        optional("cy.jdkdigital.productivelib.loot.ItemLootModifier", LootModifier.class, type ->
                field(type, "addition", ItemStackTemplate.class).ifPresent(template ->
                        field(type, "chance", float.class).ifPresent(chance ->
                                registry.registerGlobalLootModifier(type, (utils, mod) -> {
                                    var stack = ((ItemStackTemplate) read(template, mod)).create();
                                    float rate = (float) read(chance, mod);
                                    return Optional.of(GlobalLootModifierUtils.getLootModifier(utils, mod, conditions(mod),
                                            (page, remaining) -> List.of(addItem(utils, stack, remaining, rate))));
                                }))));
        optional("samebutdifferent.ecologics.neoforge.loot.AddItemModifier", LootModifier.class, type ->
                field(type, "itemKey", ResourceKey.class).ifPresent(key ->
                        addition(registry, type, (utils, mod) -> {
                            var id = ((ResourceKey<?>) read(key, mod)).identifier();
                            return BuiltInRegistries.ITEM.getOptional(id).map(Item::getDefaultInstance)
                                    .orElse(ItemStack.EMPTY);
                        })));
        optional("net.p3pp3rf1y.sophisticatedbackpacks.data.BackpackLootModifierProvider$InjectLootModifier",
                LootModifier.class, type -> field(type, "lootTable", ResourceKey.class).ifPresent(field ->
                        registry.registerGlobalLootModifier(type, (utils, mod) -> {
                            var id = ((ResourceKey<?>) read(field, mod)).identifier();
                            return Optional.of(GlobalLootModifierUtils.getLootModifier(utils, mod, conditions(mod),
                                    (page, remaining) -> {
                                        var tooltip = utils.getValueTooltip(utils, remaining).build();
                                        var node = NodeUtils.getReferenceNode(utils, id, remaining, tooltip);
                                        return List.of(new IOperation.AddOperation(stack -> true, node));
                                    }));
                        })));
    }

    private static void counted(IRegistry registry, String name) {
        optional(name, LootModifier.class, type ->
                field(type, "addedItem", Item.class).ifPresent(item -> field(type, "count", int.class)
                        .ifPresent(count -> addition(registry, type,
                                (utils, mod) -> new ItemStack((Item) read(item, mod), (int) read(count, mod))))));
    }

    private static void template(IRegistry registry, String name, String key) {
        optional(name, LootModifier.class, type ->
                field(type, key, ItemStackTemplate.class).ifPresent(template ->
                        addition(registry, type, (utils, mod) -> ((ItemStackTemplate) read(template, mod)).create())));
    }

    private static List<LootItemCondition> conditions(LootModifier mod) {
        return Arrays.asList(((MixinLootModifier) mod).getAliConditions());
    }

    private static List<LootItemCondition> testedTwice(LootModifier mod) {
        var conditions = conditions(mod);
        return Stream.concat(conditions.stream(), conditions.stream()).toList();
    }

    private static <T extends LootModifier> void addition(IRegistry registry, Class<T> type,
                                                          BiFunction<IServerUtils, T, ItemStack> item) {
        registry.registerGlobalLootModifier(type, (utils, mod) -> {
            ItemStack stack = item.apply(utils, mod);
            if (stack.isEmpty()) return Optional.empty();
            return Optional.of(GlobalLootModifierUtils.getLootModifier(utils, mod, conditions(mod),
                    (page, remaining) -> List.of(addItem(utils, stack, remaining, 1.0f))));
        });
    }

    private static IOperation addItem(IServerUtils utils, ItemStack stack, List<LootItemCondition> conditions,
                                      float baseChance) {
        var count = LootCount.of(NumberExpr.constant(stack.getCount()));
        var chance = NodeUtils.getChance(utils, conditions, baseChance);
        var tooltip = TooltipUtils.getTooltip(utils, 0, chance, count, NodeUtils.getCountLimit(stack),
                List.of(), conditions).build();
        var node = new ItemNode(NodeUtils.toFloat(chance.value()), count.value(), stack.copyWithCount(1),
                tooltip, List.of(), conditions);
        return new IOperation.AddOperation(ignored -> true, node);
    }
}
