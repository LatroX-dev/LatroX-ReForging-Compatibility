package net.latrox.reforging.resourcecompat.loot;

import com.yanny.aci.api.NumberExpr;
import com.yanny.aci.tooltip.TooltipBuilder;
import com.yanny.ali.api.IOperation;
import com.yanny.ali.api.IServerUtils;
import com.yanny.ali.neoforge.mixin.MixinLootModifier;
import com.yanny.ali.plugin.common.NodeUtils;
import com.yanny.ali.plugin.common.nodes.ItemNode;
import com.yanny.ali.plugin.glm.GlobalLootModifierUtils;
import com.yanny.ali.plugin.glm.IGlobalLootModifierPlugin.IRegistry;
import com.yanny.ali.plugin.glm.IPageLootModifier;
import com.yanny.ali.plugin.glm.LootPage;
import com.yanny.ali.plugin.glm.Match;
import com.yanny.ali.plugin.glm.PageMatch;
import com.yanny.ali.plugin.server.LootCount;
import com.yanny.ali.plugin.server.TooltipUtils;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.block.CakeBlock;
import net.minecraft.world.level.storage.loot.predicates.LootItemBlockStatePropertyCondition;
import net.minecraft.world.level.storage.loot.predicates.LootItemCondition;
import net.neoforged.neoforge.common.loot.LootModifier;

/** Read-only ALI descriptions of extra loot. Never run a modifier or sample the world's RNG. */
public final class AdditionalLootDrops {
    private static final String TRAVEL = "com.tiviacz.travelersbackpack.";
    private static final String ENCHANTING = "dev.shadowsoffire.apothic_enchanting.";

    private AdditionalLootDrops() {}

    public static void register(IRegistry registry) {
        BlockLootChanges.register(registry);
        AmountLoot.register(registry);
        optional(registry, "com.pockyl.hextale.loot.ChestItemsLoot",
                "d45d427841c286e7295050e7e07a7106e20e14795b4cc443737233cd36ae4fa9", AdditionalLootDrops::chests);
        optional(registry, TRAVEL + "loot.AddItemModifier",
                "5894260f2fa081cbbadaa07ce6a43b214f4509658663f14be324597642800af2", AdditionalLootDrops::backpacks);
        optional(registry, "vectorwing.farmersdelight.common.loot.modifier.PastrySlicingModifier",
                "b4e1b3ef361e14addb76d76b639c76135acb6d48b4903833dee49f94a18bb40d", AdditionalLootDrops::pastries);
        optional(registry, ENCHANTING + "objects.WardenLootModifier",
                "73adc67c150bbdae57dc57d687ac09687eb8afa267c4e7524c2c191cff8f3ab7", AdditionalLootDrops::warden);
    }

    private static void chests(IRegistry registry, Class<? extends LootModifier> type)
            throws ReflectiveOperationException {
        var tables = field(type, "tables", List.class);
        var entries = field(type, "entries", List.class);
        var entry = load(type.getName() + "$Entry");
        var item = entry.getMethod("item");
        var chance = entry.getMethod("chance");
        var min = entry.getMethod("min");
        var max = entry.getMethod("max");
        registry.registerGlobalLootModifier(type, (utils, mod) -> {
            var ids = Set.copyOf((List<?>) read(tables, mod));
            var drops = new ArrayList<Drop>();
            for (var e : (List<?>) read(entries, mod)) {
                var value = (Item) ((Holder<?>) invoke(item, e)).value();
                int lo = (int) invoke(min, e);
                int hi = Math.max(lo, (int) invoke(max, e));
                var amount = lo == hi ? NumberExpr.constant(lo) : NumberExpr.uniformInt(lo, hi);
                drops.add(new Drop(new ItemStack(value), (float) invoke(chance, e), amount, null));
            }
            return Optional.of(new Tables(ids, pages(utils, mod, drops)));
        });
    }

    private static void pastries(IRegistry registry, Class<? extends LootModifier> type)
            throws ReflectiveOperationException {
        var slice = field(type, "pastrySlice", Item.class);
        var pie = load("vectorwing.farmersdelight.common.block.PieBlock");
        registry.registerGlobalLootModifier(type, (utils, mod) -> {
            // These definitions select exactly one block. ALI checks that block on the page
            // and keeps the knife condition. Bites describe a block state, not a random roll.
            var states = Arrays.stream(((MixinLootModifier) mod).getAliConditions())
                    .filter(LootItemBlockStatePropertyCondition.class::isInstance)
                    .map(LootItemBlockStatePropertyCondition.class::cast).toList();
            if (states.size() != 1 || states.getFirst().properties().isPresent()) return Optional.empty();
            var block = states.getFirst().block().value().getClass();
            int total = portions(block, pie);
            if (total == 0) return Optional.empty();
            var drop = new Drop(new ItemStack((Item) read(slice, mod)), 1, NumberExpr.range(1, total),
                    total + " slices when whole. Subtract one for each bite already eaten.");
            return Optional.of(pages(utils, mod, List.of(drop)));
        });
    }

    private static int portions(Class<?> block, Class<?> pie) {
        return CakeBlock.class.isAssignableFrom(block) ? 7 : pie.isAssignableFrom(block) ? 4 : 0;
    }

    private static void warden(IRegistry registry, Class<? extends LootModifier> type)
            throws ReflectiveOperationException {
        var table = field(type, "WARDEN_TABLE_ID", Identifier.class);
        var item = field(load(ENCHANTING + "Ench$Items"), "WARDEN_TENDRIL", Holder.class);
        registry.registerGlobalLootModifier(type, (utils, mod) -> {
            var value = (Item) ((Holder<?>) read(item, null)).value();
            var level = TooltipUtils.level(utils.getServerLevel().holderOrThrow(Enchantments.LOOTING));
            var drop = new Drop(new ItemStack(value), 1, tendrilCount(level),
                    "One guaranteed. A second has a 10% chance, plus 10 percentage points per Looting level on the tool.");
            return Optional.of(new Tables(Set.of(read(table, null)), pages(utils, mod, List.of(drop))));
        });
    }

    private static NumberExpr tendrilCount(NumberExpr level) {
        var one = NumberExpr.constant(1);
        var probability = NumberExpr.min(one, NumberExpr.mul(NumberExpr.constant(0.1), NumberExpr.add(one, level)));
        return NumberExpr.add(one, NumberExpr.binomial(one, probability));
    }

    private static void backpacks(IRegistry registry, Class<? extends LootModifier> type)
            throws ReflectiveOperationException {
        var common = load(TRAVEL + "config.TravelersBackpackConfig").getField("COMMON");
        var enabled = common.getType().getField("enableLoot");
        var item = field(type, "item", Item.class);
        var backpack = load(TRAVEL + "item.TravelersBackpackItem");
        var standard = load(TRAVEL + "init.ModItems").getField("STANDARD_TRAVELERS_BACKPACK");
        var withTanks = type.getMethod("withTanksUpgrade", Item.class);
        var renderInfo = load(TRAVEL + "init.ModDataComponents").getField("RENDER_INFO");
        var empty = load(TRAVEL + "component.RenderInfo").getField("EMPTY");
        registry.registerGlobalLootModifier(type, (utils, mod) -> {
            var enableLoot = (Supplier<?>) read(enabled, read(common, null));
            var value = (Item) read(item, mod);
            ItemStack stack;
            String note = null;
            if (value == ((Supplier<?>) read(standard, null)).get()) {
                // One roll produces one backpack. Separate color nodes would imply independent drops.
                stack = value.getDefaultInstance();
                setRenderInfo(stack, read(renderInfo, null), read(empty, null));
                note = "66% chance of a random dye color. All 16 colors are equally likely. Otherwise undyed.";
            } else if (backpack.isInstance(value)) {
                stack = (ItemStack) invoke(withTanks, mod, value);
                note = "Starts with the Tanks Upgrade.";
            } else {
                stack = new ItemStack(value);
            }
            var drop = new Drop(stack, 1, NumberExpr.constant(stack.getCount()), note);
            return Optional.of(new Configured(enableLoot, pages(utils, mod, List.of(drop))));
        });
    }

    @SuppressWarnings("unchecked")
    private static void setRenderInfo(ItemStack stack, Object supplier, Object empty) {
        stack.set((DataComponentType<Object>) ((Supplier<?>) supplier).get(), empty);
    }

    private static IPageLootModifier pages(IServerUtils utils, LootModifier mod, List<Drop> drops) {
        var conditions = Arrays.asList(((MixinLootModifier) mod).getAliConditions());
        return GlobalLootModifierUtils.getLootModifier(utils, mod, conditions,
                (page, remaining) -> drops.stream().map(drop -> drop.add(utils, remaining)).toList());
    }

    // A hardcoded table check in doApply resolves ALI's UNKNOWN page result. Preserve all remaining
    // data pack conditions, including vetoes, in the same way ALI handles its native modifiers.
    private record Tables(Set<?> ids, IPageLootModifier delegate) implements IPageLootModifier {
        @Override public PageMatch test(LootPage page) {
            if (page.tableId() == null || !ids.contains(page.tableId())) return PageMatch.NO;
            var result = delegate.test(page);
            return result.match() == Match.UNKNOWN ? new PageMatch(Match.YES, result.unexplained()) : result;
        }

        @Override public List<IOperation> getOperations(LootPage page, PageMatch match) {
            return match.match() == Match.YES ? delegate.getOperations(page, match) : List.of();
        }
    }

    private record Configured(Supplier<?> enabled, IPageLootModifier delegate) implements IPageLootModifier {
        @Override public PageMatch test(LootPage page) {
            return Boolean.TRUE.equals(enabled.get()) ? delegate.test(page) : PageMatch.NO;
        }

        @Override public List<IOperation> getOperations(LootPage page, PageMatch match) {
            return match.match() != Match.NO && Boolean.TRUE.equals(enabled.get())
                    ? delegate.getOperations(page, match) : List.of();
        }
    }

    record Drop(ItemStack stack, float rate, NumberExpr amount, String note) {
        IOperation add(IServerUtils utils, List<LootItemCondition> conditions) {
            var count = LootCount.of(amount);
            var chance = NodeUtils.getChance(utils, conditions, rate);
            var tooltip = TooltipUtils.getTooltip(utils, 0, chance, count, NodeUtils.getCountLimit(stack),
                    List.of(), conditions);
            if (note != null) tooltip.add(TooltipBuilder.value(note));
            var node = new ItemNode(NodeUtils.toFloat(chance.value()), amount, stack.copyWithCount(1),
                    tooltip.build(), List.of(), conditions);
            return new IOperation.AddOperation(ignored -> true, node);
        }
    }

    interface Installer {
        void install(IRegistry registry, Class<? extends LootModifier> type) throws ReflectiveOperationException;
    }

    // A new release may keep the same fields but change its Java-only drop rules. Let ALI report
    // unreviewed classes as usual until the adapter has been checked against the new implementation.
    static void optional(IRegistry registry, String name, String hash, Installer installer) {
        try {
            var type = load(name);
            if (!LootModifier.class.isAssignableFrom(type)) return;
            try (var bytes = type.getResourceAsStream("/" + name.replace('.', '/') + ".class")) {
                if (bytes == null || !HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                        .digest(bytes.readAllBytes())).equals(hash)) return;
            }
            installer.install(registry, type.asSubclass(LootModifier.class));
        } catch (ClassNotFoundException | NoSuchFieldException | NoSuchMethodException ignored) {
            // Optional dependency absent or incompatible.
        } catch (IOException | NoSuchAlgorithmException | ReflectiveOperationException failure) {
            throw new IllegalStateException("Cannot inspect " + name, failure);
        }
    }

    static Class<?> load(String name) throws ClassNotFoundException {
        return Class.forName(name, false, AdditionalLootDrops.class.getClassLoader());
    }

    static Field field(Class<?> owner, String name, Class<?> expected) throws NoSuchFieldException {
        var field = owner.getDeclaredField(name);
        if (field.getType() != expected || !field.trySetAccessible()) throw new NoSuchFieldException(name);
        return field;
    }

    static Object read(Field field, Object source) {
        try {
            return field.get(source);
        } catch (IllegalAccessException ex) {
            throw new IllegalStateException("Cannot read " + field, ex);
        }
    }

    static Object invoke(Method method, Object target, Object... args) {
        try {
            return method.invoke(target, args);
        } catch (ReflectiveOperationException ex) {
            throw new IllegalStateException("Cannot call " + method, ex);
        }
    }
}
