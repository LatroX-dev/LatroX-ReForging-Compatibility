package net.latrox.reforging.resourcecompat.loot;

import com.yanny.ali.api.IServerRegistry;
import com.yanny.ali.api.TradeLevel;
import it.unimi.dsi.fastutil.ints.Int2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.trading.TradeSet;

/** ALI metadata only. Resolve the mod's actual data-pack trade sets on each server reload. */
public final class TradingSources {
    static final List<String> JOBS = List.of("armorer", "butcher", "cartographer", "cleric", "farmer",
            "fisherman", "fletcher", "leatherworker", "librarian", "mason", "shepherd", "toolsmith", "weaponsmith");
    private static final String ALIEN = "org.exodusstudio.stellaris.common.entities.alien.";

    private TradingSources() {}

    public static void register(IServerRegistry registry) {
        if (ContextualEntries.matches("net.mehvahdjukaar.supplementaries.common.entities.RedMerchantEntity",
                "414095c2694425d21a54da7a58348fc9c6479851c686ee2ca8a14fa33b9a853d")) {
            Identifier merchant = Identifier.parse("supplementaries:red_merchant");
            BuiltInRegistries.ENTITY_TYPE.getOptional(merchant).ifPresent(type ->
                    registry.registerTrades(merchant, type, utils -> {
                        var levels = new Int2ObjectLinkedOpenHashMap<TradeLevel>();
                        levels.put(1, new TradeLevel.OfSet(ResourceKey.create(Registries.TRADE_SET, merchant)));
                        return levels;
                    }));
        }

        if (!ContextualEntries.matches(ALIEN + "AlienEntity",
                "eb9001645b88eecd9007793773178247cc6ae663d089f9360d28daa188af97fd")
                || !ContextualEntries.matches(ALIEN + "AlienJobs",
                "ac1ef62ae5eb9f32cf8b6715861637834549f67822a219e4d4029c7ce051febe")) return;
        // Each job is a distinct page. Mixing the jobs would imply that all of them are offered together.
        BuiltInRegistries.ENTITY_TYPE.getOptional(Identifier.parse("stellaris:alien")).ifPresent(type -> {
            for (String job : JOBS) {
                var page = Identifier.fromNamespaceAndPath("reforging_resource_compat", "alien_" + job);
                registry.registerTrades(page, type, utils -> {
                    var sets = utils.lookupProvider().lookupOrThrow(Registries.TRADE_SET);
                    return alienLevels(job, key -> sets.get(key).isPresent());
                });
            }
        });
    }

    static Int2ObjectMap<TradeLevel> alienLevels(String job, Predicate<ResourceKey<TradeSet>> exists) {
        var levels = new Int2ObjectLinkedOpenHashMap<TradeLevel>();
        for (int level = 1; level <= 5; level++) {
            var id = Identifier.fromNamespaceAndPath("stellaris", "alien/" + job + "/" + level);
            var key = ResourceKey.create(Registries.TRADE_SET, id);
            if (exists.test(key)) levels.put(level, new TradeLevel.OfSet(key));
        }
        return levels;
    }
}
