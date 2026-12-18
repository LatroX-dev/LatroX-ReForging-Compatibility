package net.latrox.reforging.resourcecompat.loot;

import com.yanny.aci.api.NumberExpr;
import com.yanny.ali.api.IOperation;
import com.yanny.ali.api.IServerUtils;
import com.yanny.ali.plugin.glm.IGlobalLootModifierPlugin.IRegistry;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.common.loot.IGlobalLootModifier;
import net.neoforged.neoforge.registries.DeferredHolder;

/** Arcadia Pets uses distinct table sets and runtime rates for its two chest tiers. */
final class PetBagDrops {
    private static final String BASE = "com.arcadia.pets.";
    private final Field tables, rarities, enabled, chest, weights, supplies, essence, tokens, token1, token2;
    private final Field treat, snack, star, skin1, skin2;
    private final Method createBag, tagBag;
    private final boolean endgame;

    private PetBagDrops(Class<?> modifier, String tier) throws ReflectiveOperationException {
        var config = TableDrops.optional(BASE + "config.PetPoolConfig");
        var items = TableDrops.optional(BASE + "PetsModItems");
        endgame = tier.equals("ENDGAME");
        tables = modifier.getDeclaredField(tier + "_TABLES");
        rarities = modifier.getDeclaredField(tier + "_RARITIES");
        enabled = TableDrops.optional(BASE + "PetsGlobalFlags").getField("CHEST_DROPS_ENABLED");
        chest = config.getField("CACHED_" + tier + "_CHEST_PERMILLE");
        weights = config.getField("CACHED_" + tier + "_TIER_WEIGHTS");
        supplies = config.getField("CACHED_SUPPLIES_" + tier + "_PERMILLE");
        essence = config.getField("CACHED_ESSENCE_" + tier + "_PERMILLE");
        tokens = config.getField("CACHED_SKIN_TOKEN_LOOT");
        token1 = config.getField("CACHED_SKIN_TOKEN_1_" + tier);
        token2 = config.getField("CACHED_SKIN_TOKEN_2_" + tier);
        treat = items.getField("PET_TREAT");
        snack = items.getField("PET_SNACK");
        star = items.getField("STAR_ESSENCE");
        skin1 = items.getField("SKIN_TOKEN_1");
        skin2 = items.getField("SKIN_TOKEN_2");
        createBag = modifier.getDeclaredMethod("bagForRarity", TableDrops.optional(BASE + "item.PetRarity"));
        tagBag = TableDrops.optional(BASE + "item.PetBagItem").getMethod("tagChestDrop", ItemStack.class, boolean.class);
        if (!tables.trySetAccessible() || !rarities.trySetAccessible() || !createBag.trySetAccessible()) {
            throw new IllegalAccessException("Arcadia Pets chest configuration not accessible");
        }
    }

    static void register(IRegistry registry) {
        try {
            var type = TableDrops.optional(BASE + "loot.PetBagLootModifier").asSubclass(IGlobalLootModifier.class);
            Field tier = type.getDeclaredField("tier");
            if (!tier.trySetAccessible()) return;
            var common = new PetBagDrops(type, "COMMON");
            var endgame = new PetBagDrops(type, "ENDGAME");
            registry.registerGlobalLootModifier(type, (utils, mod) -> {
                try {
                    var provider = switch (((Enum<?>) tier.get(mod)).name()) {
                        case "COMMON" -> common;
                        case "ENDGAME" -> endgame;
                        default -> null;
                    };
                    if (provider == null) return Optional.empty();
                    var ids = ((Set<?>) provider.tables.get(null)).stream().map(Identifier.class::cast)
                            .collect(Collectors.toUnmodifiableSet());
                    return Optional.of(new TableDrops(ids, () -> provider.drops(utils)));
                } catch (IllegalAccessException failure) {
                    throw new IllegalStateException(failure);
                }
            });
        } catch (ReflectiveOperationException ignored) {
            // Different or absent optional dependency. Retain ALI's normal fallback.
        }
    }

    // rollRarity falls back to the first rarity for an empty distribution or excess entries.
    static double[] distribution(int[] weights, int count) {
        var odds = new double[count];
        int total = Arrays.stream(weights).sum();
        if (total <= 0) {
            odds[0] = 1;
            return odds;
        }
        int cumulative = 0, assigned = 0;
        for (int i = 0; i < Math.min(weights.length, count); i++) {
            cumulative += weights[i];
            int bound = Math.clamp(cumulative, assigned, total);
            odds[i] = (bound - assigned) / (double) total;
            assigned = bound;
        }
        odds[0] += (total - assigned) / (double) total;
        return odds;
    }

    private List<IOperation> drops(IServerUtils utils) {
        try {
            if (!enabled.getBoolean(null)) return List.of();
            var results = new ArrayList<IOperation>();
            var tiers = (Object[]) rarities.get(null);
            var odds = distribution((int[]) weights.get(null), tiers.length);
            for (int i = 0; i < tiers.length; i++) {
                double probability = odds[i] * rate(chest, 1000);
                if (probability <= 0) continue;
                // Both helpers touch only this fresh display stack. No loot roll is executed.
                ItemStack bag = (ItemStack) createBag.invoke(null, tiers[i]);
                if (bag.isEmpty()) continue;
                tagBag.invoke(null, bag, endgame);
                results.add(TableDrops.add(utils, bag, probability, NumberExpr.constant(1), null));
            }
            double supply = rate(supplies, 1000) * 0.5;
            if (supply > 0) {
                for (Field choice : List.of(treat, snack)) {
                    results.add(TableDrops.add(utils, stack(choice), supply, NumberExpr.uniformInt(1, 2), null));
                }
            }
            if (rate(essence, 1000) > 0) results.add(single(utils, star, rate(essence, 1000)));
            if (tokens.getBoolean(null)) {
                if (rate(token1, 10000) > 0) results.add(single(utils, skin1, rate(token1, 10000)));
                if (rate(token2, 10000) > 0) results.add(single(utils, skin2, rate(token2, 10000)));
            }
            return results;
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException(failure);
        }
    }

    private static double rate(Field field, int denominator) throws IllegalAccessException {
        return Math.clamp(field.getInt(null) / (double) denominator, 0, 1);
    }

    private static ItemStack stack(Field field) throws IllegalAccessException {
        return new ItemStack((Item) ((DeferredHolder<?, ?>) field.get(null)).get());
    }

    private static IOperation single(IServerUtils utils, Field field, double rate) throws IllegalAccessException {
        return TableDrops.add(utils, stack(field), rate, NumberExpr.constant(1), null);
    }
}
