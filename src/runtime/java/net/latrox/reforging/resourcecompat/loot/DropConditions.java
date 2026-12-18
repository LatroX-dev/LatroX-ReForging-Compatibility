package net.latrox.reforging.resourcecompat.loot;

import static net.latrox.reforging.resourcecompat.loot.AdditionalLootDrops.*;
import com.mojang.serialization.MapCodec;
import com.yanny.aci.tooltip.TooltipBuilder;
import com.yanny.ali.api.IServerRegistry;
import com.yanny.ali.plugin.glm.Verdict;
import net.minecraft.advancements.criterion.EntitySubPredicate;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.level.storage.loot.predicates.LootItemCondition;
import java.util.function.Supplier;

/** Conditions used by the Apotheosis gem and Artifacts replacement rolls. */
public final class DropConditions {
    private DropConditions() {}

    public static void register(IServerRegistry registry) {
        try {
            String kill = "dev.shadowsoffire.apotheosis.loot.conditions.KilledByRealPlayerCondition";
            if (ContextualEntries.matches(kill, "5c71ab32243ca21b5ed28541ee5f7bb8a2877397c3f0cb4973989296861d743e")) {
                registry.registerConditionTooltip(load(kill).asSubclass(LootItemCondition.class),
                        (u, term) -> TooltipBuilder.value("Requires a player attacker. Fake players do not count."));
            }
            String monster = "dev.shadowsoffire.apotheosis.advancements.predicates.MonsterPredicate";
            if (ContextualEntries.matches(monster, "6b72e3f54181da85c39f6e95325c3f80f7ab3e02813c72a9ebf309b34c74f78f")) {
                monsters(registry, load(monster).asSubclass(EntitySubPredicate.class));
            }
            String config = "artifacts.loot.ConfigValueChance";
            if (ContextualEntries.matches(config, "a94c4b64e514fb24dc5181bef3d17728e5bc55032e7ad651bfb1479a625462d4")) {
                var type = load(config).asSubclass(LootItemCondition.class);
                var rule = field(type, "chanceConfig", load(config + "$ChanceConfig"));
                var value = field(rule.getType(), "value", Supplier.class);
                registry.registerConditionTooltip(type, (u, term) -> {
                    var setting = read(rule, term);
                    var chance = (Number) ((Supplier<?>) read(value, setting)).get();
                    return TooltipBuilder.value("Artifacts " + setting + " chance " + ContextualDrops.percent(chance.floatValue()));
                });
            }
        } catch (ClassNotFoundException | NoSuchFieldException ignored) {
            // Different schemas retain upstream handling.
        }
    }

    @SuppressWarnings("unchecked")
    private static <T extends EntitySubPredicate> void monsters(IServerRegistry registry, Class<T> type)
            throws NoSuchFieldException {
        var codec = (MapCodec<T>) read(type.getField("CODEC"), null);
        registry.registerEntitySubPredicateTooltip(codec, (utils, term) -> TooltipBuilder.value("Monster"));
        registry.registerEntitySubPredicateResolver(codec, (utils, term, page) -> {
            if (page.entityTypes().isEmpty()) return Verdict.UNKNOWN;
            var samples = page.samples().get();
            if (samples.size() != page.entityTypes().size()) return Verdict.UNKNOWN;
            long count = samples.stream().filter(Monster.class::isInstance).count();
            return count == 0 ? Verdict.NO : count == samples.size() ? Verdict.yes(true) : Verdict.UNKNOWN;
        });
    }
}
