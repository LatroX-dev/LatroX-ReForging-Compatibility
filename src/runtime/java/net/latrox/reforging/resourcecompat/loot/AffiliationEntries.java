package net.latrox.reforging.resourcecompat.loot;

import static net.latrox.reforging.resourcecompat.loot.AdditionalLootDrops.*;
import com.yanny.aci.tooltip.TooltipBuilder;
import com.yanny.ali.api.IServerRegistry;
import com.yanny.ali.plugin.common.NodeUtils;
import com.yanny.ali.plugin.common.nodes.GroupNode;
import com.yanny.ali.plugin.server.TooltipUtils;
import java.lang.reflect.Method;
import java.util.List;
import net.minecraft.world.level.storage.loot.entries.LootPoolEntryContainer;

/** Use Spell Engine's unaffiliated path. Player-specific relative weights cannot be global. */
public final class AffiliationEntries {
    private static final String TYPE = "net.spell_engine.rpg_series.loot.AffiliationGroupEntry";

    private AffiliationEntries() {}

    public static void register(IServerRegistry registry) {
        if (!ContextualEntries.matches(TYPE, "1b53f68a5941e416d9fa3d64d8260f7fcce9fda7a0af50bcb82ca24684ab98a2")) return;
        try {
            var type = load(TYPE).asSubclass(LootPoolEntryContainer.class);
            var children = type.getMethod("children");
            var bonus = field(type, "extraWeight", float.class);
            var operation = field(type, "operation", load("net.spell_engine.rpg_series.loot.LootConfig$Behavior$WeightOperation"));
            var team = field(type, "includeTeam", boolean.class);
            registry.registerEntryChildren(type, (utils, entry) -> entries(children, entry));
            registry.registerEntryWeight(type, (utils, entry, notes) ->
                    NodeUtils.getTotalWeight(utils, entries(children, entry), notes));
            registry.registerEntry(type, (utils, entry, weight, rolls, notes, functions, conditions) -> {
                var tooltip = TooltipUtils.getGroupTooltip();
                var scope = (boolean) read(team, entry) ? "Player or team" : "Player";
                tooltip.add(TooltipBuilder.value("Base chances shown without class affiliation."));
                tooltip.add(TooltipBuilder.value(scope + " affiliation redistributes weights among these choices."));
                tooltip.add(TooltipBuilder.value("Matching items: " + read(operation, entry) + " " + read(bonus, entry)));
                var nodes = NodeUtils.getChildren(utils, entries(children, entry), weight, rolls, notes, functions,
                        NodeUtils.getAllConditions(entry, conditions));
                return new GroupNode(nodes, tooltip.build());
            });
        } catch (ClassNotFoundException | NoSuchMethodException | NoSuchFieldException ignored) {
            // Leave unsupported versions to the upstream plugin.
        }
    }

    private static List<LootPoolEntryContainer> entries(Method method, LootPoolEntryContainer entry) {
        return ((List<?>) invoke(method, entry)).stream().map(LootPoolEntryContainer.class::cast).toList();
    }
}
