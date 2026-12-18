package net.latrox.reforging.resourcecompat.loot;

import static net.latrox.reforging.resourcecompat.loot.AdditionalLootDrops.field;
import static net.latrox.reforging.resourcecompat.loot.AdditionalLootDrops.invoke;
import static net.latrox.reforging.resourcecompat.loot.AdditionalLootDrops.load;
import static net.latrox.reforging.resourcecompat.loot.AdditionalLootDrops.read;

import com.yanny.aci.tooltip.TooltipBuilder;
import com.yanny.ali.api.IServerRegistry;
import com.yanny.ali.plugin.common.NodeUtils;
import com.yanny.ali.plugin.common.nodes.DynamicNode;
import com.yanny.ali.plugin.server.TooltipUtils;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.Method;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import net.minecraft.resources.Identifier;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.level.storage.loot.entries.LootPoolSingletonContainer;

/** ALI metadata for tables consumed directly by mod code and player-dependent pool entries. */
public final class ContextualEntries {
    private static final String APOTH = "dev.shadowsoffire.apotheosis.";

    private ContextualEntries() {}

    public static void register(IServerRegistry registry) {
        references(registry);
        if (!matches(APOTH + "loot.entry.ContextualLootPoolEntry",
                "fe3d1f4113fc3015ee3b492038c931890bade16f619d84dc65549124aba3bdc1")
                || !matches(APOTH + "tiers.GenContext",
                "55d55a01c6c2f3ecf985757ba715ebf5c9ad130f7be1de872b79bba331ab3772")) return;
        dynamic(registry, false, "65656a6808dff7d79440ddde5cdb6c399abef1a8854bb1189ce7deec77e4e16d");
        dynamic(registry, true, "01f9ece4ca443188238586e5bcfe1c4cf8d87a96adcefd882b512bc5b1a51568");
    }

    // These are genuine Java references. They are gameplay tables even though their paths
    // start with "entities/". A mapping to a mob's death loot would advertise the wrong source.
    private static void references(IServerRegistry registry) {
        if (matches("jagm.jagmkiwis.KiwiDigGoal",
                "1e79b63e6506594a57338935b842260756fa524ff548f2f73ac5cb41890ad1b2"))
            registry.registerLootTableReference(Identifier.parse("jagmkiwis:entities/kiwi_diggables"));
        if (!matches("de.markusbordihn.easymobfarm.loot.LootManager",
                "b48c30369676fde7b0df702af17cdaab01325c2c396dc7517722febb3515d657")) return;
        for (String id : List.of("bonus/minecraft/goat", "bonus/minecraft/pillager_leader",
                "fallback/iceandfire/fire_dragon", "fallback/iceandfire/ice_dragon",
                "fallback/iceandfire/lightning_dragon", "fallback/minecraft/ender_dragon",
                "fallback/minecraft/evoker", "fallback/minecraft/illusioner", "fallback/minecraft/phantom",
                "fallback/minecraft/pillager", "fallback/minecraft/ravager", "fallback/minecraft/vex",
                "fallback/minecraft/vindicator")) {
            registry.registerLootTableReference(Identifier.fromNamespaceAndPath("easy_mob_farm", "entities/" + id));
        }
    }

    private static void dynamic(IServerRegistry registry, boolean gem, String hash) {
        String name = APOTH + "loot.entry." + (gem ? "GemLootPoolEntry" : "AffixLootPoolEntry");
        if (!matches(name, hash)) return;
        try {
            var type = load(name).asSubclass(LootPoolSingletonContainer.class);
            var quality = field(LootPoolSingletonContainer.class, "quality", int.class);
            var choices = field(type, gem ? "gems" : "entries", Set.class);
            var grades = field(type, gem ? "purities" : "rarities", Set.class);
            var getId = load("dev.shadowsoffire.placebo.dynreg.DynamicHolder").getMethod("getId");
            registry.registerEntry(type, (utils, entry, weight, total, notes, functions, conditions) -> {
                // Use the same roll calculation and inherited metadata as ALI's vanilla DynamicLoot.
                var chance = NodeUtils.getChance(utils, entry, weight, total, notes);
                var tooltip = TooltipUtils.getDynamicTooltip(utils, (int) read(quality, entry), chance,
                        NodeUtils.getAllFunctions(entry, functions), NodeUtils.getAllConditions(entry, conditions));
                tooltip.add(TooltipBuilder.value(gem ? "Apotheosis gem" : "Apotheosis affix item"));
                tooltip.add(TooltipBuilder.value("Requires a player. Chance is for the pool entry."));
                tooltip.add(TooltipBuilder.value("Selection uses world tier, luck, dimension, biome and game stages."));
                options(tooltip, gem ? "Gem pool" : "Item pool", (Set<?>) read(choices, entry), getId);
                options(tooltip, gem ? "Purity" : "Rarity", (Set<?>) read(grades, entry), getId);
                return new DynamicNode(NodeUtils.toFloat(chance.value()), tooltip.build());
            });
        } catch (ClassNotFoundException | NoSuchFieldException | NoSuchMethodException ignored) {
            // An unrecognized installation retains ALI's default handling.
        }
    }

    private static void options(TooltipBuilder tooltip, String title, Set<?> values, Method getId) {
        if (values.isEmpty()) {
            tooltip.add(TooltipBuilder.value(title + " uses the eligible registry entries."));
            return;
        }
        tooltip.add(TooltipBuilder.value(title));
        values.stream().map(v -> v instanceof StringRepresentable named
                ? named.getSerializedName() : invoke(getId, v).toString()).sorted()
                .forEach(id -> tooltip.add(TooltipBuilder.value(id)));
    }

    static boolean matches(String name, String hash) {
        // NeoForge keeps resources module-local. Ask the module owning the exact reviewed class.
        try (var bytes = load(name).getResourceAsStream("/" + name.replace('.', '/') + ".class")) {
            return bytes != null && HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(bytes.readAllBytes())).equals(hash);
        } catch (ClassNotFoundException missing) {
            return false;
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        } catch (NoSuchAlgorithmException failure) {
            throw new AssertionError(failure);
        }
    }
}
