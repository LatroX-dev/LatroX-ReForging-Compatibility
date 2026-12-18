package net.latrox.reforging.resourcecompat.loot;

import com.yanny.aci.api.NumberExpr;
import com.yanny.aci.tooltip.TooltipBuilder;
import com.yanny.ali.api.IOperation;
import com.yanny.ali.api.IServerUtils;
import com.yanny.ali.plugin.common.NodeUtils;
import com.yanny.ali.plugin.common.nodes.ItemNode;
import com.yanny.ali.plugin.glm.IGlobalLootModifierPlugin.IRegistry;
import com.yanny.ali.plugin.glm.IPageLootModifier;
import com.yanny.ali.plugin.glm.LootPage;
import com.yanny.ali.plugin.glm.Match;
import com.yanny.ali.plugin.glm.PageMatch;
import com.yanny.ali.plugin.server.LootCount;
import com.yanny.ali.plugin.server.TooltipUtils;
import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.DoubleSupplier;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.common.loot.IGlobalLootModifier;

/** These modifiers implement IGlobalLootModifier directly, selecting tables in Java. */
public record TableDrops(Set<Identifier> tables, Supplier<List<IOperation>> drops) implements IPageLootModifier {
    private static final String ALEX = "com.github.alexthe668.alexsmobs.";
    private static final String LEAVES = "Requires breaking leaves without shears or Silk Touch.";

    @Override public PageMatch test(LootPage page) {
        return page.tableId() != null && tables.contains(page.tableId())
                ? new PageMatch(Match.YES, List.of()) : PageMatch.NO;
    }

    @Override public List<IOperation> getOperations(LootPage page, PageMatch match) {
        return match.match() == Match.YES ? drops.get() : List.of();
    }

    public static void register(IRegistry registry) {
        try {
            Class<?> config = optional(ALEX + "config.AMConfig");
            Field chests = config.getField("addLootToChests");
            Field shoes = config.getField("tusklinShoesBarteringChance");
            Field bananas = config.getField("bananaChance");
            Field blossoms = config.getField("acaciaBlossomChance");
            alex(registry, "AncientDart", chests, "ancient_dart", () -> 1, null,
                    "chests/jungle_temple", "chests/jungle_temple_dispenser");
            alex(registry, "Pigshoes", chests, "pigshoes", () -> number(shoes), null, "gameplay/piglin_bartering");
            alex(registry, "Banana", config.getField("bananasDropFromLeaves"), "banana",
                    () -> leafChance(number(bananas)), LEAVES, "blocks/jungle_leaves");
            alex(registry, "Blossom", config.getField("acaciaBlossomsDropFromLeaves"), "acacia_blossom",
                    () -> leafChance(number(blossoms)), LEAVES, "blocks/acacia_leaves");
        } catch (ClassNotFoundException | NoSuchFieldException ignored) {
            // Optional dependency or schema missing. Leave missing modifiers to ALI.
        }
        PetBagDrops.register(registry);
    }

    static Class<?> optional(String name) throws ClassNotFoundException {
        return Class.forName(name, false, TableDrops.class.getClassLoader());
    }

    static double leafChance(double denominator) {
        // Both mods' leaf checks use nextInt(n) == 0 and short-circuit for n < 1.
        return 1.0 / Math.max(denominator, 1);
    }

    private static double number(Field field) {
        try {
            return field.getDouble(null);
        } catch (IllegalAccessException failure) {
            throw new IllegalStateException(failure);
        }
    }

    private static void alex(IRegistry registry, String name, Field enabled, String item, DoubleSupplier rate,
                             String note, String... paths) throws ClassNotFoundException {
        var type = optional(ALEX + "misc." + name + "LootModifier").asSubclass(IGlobalLootModifier.class);
        var tables = Arrays.stream(paths).map(Identifier::withDefaultNamespace).collect(Collectors.toUnmodifiableSet());
        var id = Identifier.fromNamespaceAndPath("alexsmobs", item);
        registry.registerGlobalLootModifier(type, (utils, mod) -> Optional.of(new TableDrops(tables, () -> {
            try {
                if (!enabled.getBoolean(null)) return List.of();
                var stack = BuiltInRegistries.ITEM.getValueOrThrow(net.minecraft.resources.ResourceKey.create(
                        net.minecraft.core.registries.Registries.ITEM, id)).getDefaultInstance();
                return List.of(add(utils, stack, rate.getAsDouble(), NumberExpr.constant(1), note));
            } catch (IllegalAccessException failure) {
                throw new IllegalStateException(failure);
            }
        })));
    }

    static IOperation add(IServerUtils utils, ItemStack stack, double rate, NumberExpr amount, String note) {
        var chance = LootCount.of(NumberExpr.constant(rate));
        var count = LootCount.of(amount);
        var tooltip = TooltipUtils.getTooltip(utils, 0, chance, count, NodeUtils.getCountLimit(stack),
                List.of(), List.of());
        if (note != null) tooltip.add(TooltipBuilder.value(note));
        var node = new ItemNode(NodeUtils.toFloat(chance.value()), amount, stack, tooltip.build(), List.of(), List.of());
        return new IOperation.AddOperation(ignored -> true, node);
    }
}
