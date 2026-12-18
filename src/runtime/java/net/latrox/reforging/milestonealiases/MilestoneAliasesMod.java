package net.latrox.reforging.milestonealiases;

import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.registries.RegisterEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Common-side (client, LAN, and dedicated server) NeoForge registry alias registration
 * for seamless world migration from the legacy Matrix / Core IDs to Keystone / ApeX IDs.
 *
 * <p>Uses NeoForge's native {@link Registry#addAlias(Identifier, Identifier)} during
 * {@link RegisterEvent} before registries freeze, migrating existing inventories,
 * storage networks, backpacks, item frames, and placed trophy blocks losslessly.
 */
@Mod(MilestoneAliasesMod.MOD_ID)
public final class MilestoneAliasesMod {
    public static final String MOD_ID = "reforging_milestone_aliases";
    private static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    public static final Map<Identifier, Identifier> ITEM_ALIASES = buildItemAliases();
    public static final Map<Identifier, Identifier> BLOCK_ALIASES = buildBlockAliases();

    private static Map<Identifier, Identifier> buildItemAliases() {
        Map<Identifier, Identifier> map = new LinkedHashMap<>();
        map.put(id("reforging_core"),              id("reforging_apex"));
        map.put(id("reforging_core_trophy"),       id("reforging_apex_trophy"));
        map.put(id("reforging_power_matrix"),      id("reforging_power_keystone"));
        map.put(id("reforging_automation_matrix"), id("reforging_automation_keystone"));
        map.put(id("reforging_life_matrix"),       id("reforging_life_keystone"));
        map.put(id("reforging_culinary_matrix"),   id("reforging_culinary_keystone"));
        map.put(id("reforging_arcane_matrix"),     id("reforging_arcane_keystone"));
        map.put(id("reforging_expedition_matrix"), id("reforging_expedition_keystone"));
        map.put(id("reforging_combat_matrix"),     id("reforging_combat_keystone"));
        map.put(id("reforging_cosmos_matrix"),     id("reforging_cosmos_keystone"));
        map.put(id("reforging_matter_matrix"),     id("reforging_matter_keystone"));
        return Collections.unmodifiableMap(map);
    }

    private static Map<Identifier, Identifier> buildBlockAliases() {
        Map<Identifier, Identifier> map = new LinkedHashMap<>();
        map.put(id("reforging_core_trophy"), id("reforging_apex_trophy"));
        return Collections.unmodifiableMap(map);
    }

    private static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath("kubejs", path);
    }

    public MilestoneAliasesMod(IEventBus modBus) {
        modBus.addListener(MilestoneAliasesMod::onRegister);
    }

    private static void onRegister(RegisterEvent event) {
        if (event.getRegistryKey().equals(Registries.ITEM)) {
            int count = registerItemAliases(event.getRegistry());
            LOGGER.info("[ReForging MilestoneAliases] Registered {} native item migration aliases (matrix/core -> keystone/apex)", count);
        } else if (event.getRegistryKey().equals(Registries.BLOCK)) {
            int count = registerBlockAliases(event.getRegistry());
            LOGGER.info("[ReForging MilestoneAliases] Registered {} native block migration aliases (core_trophy -> apex_trophy)", count);
        }
    }

    public static int registerItemAliases(Registry<?> itemRegistry) {
        for (Map.Entry<Identifier, Identifier> entry : ITEM_ALIASES.entrySet()) {
            itemRegistry.addAlias(entry.getKey(), entry.getValue());
        }
        return ITEM_ALIASES.size();
    }

    public static int registerBlockAliases(Registry<?> blockRegistry) {
        for (Map.Entry<Identifier, Identifier> entry : BLOCK_ALIASES.entrySet()) {
            blockRegistry.addAlias(entry.getKey(), entry.getValue());
        }
        return BLOCK_ALIASES.size();
    }
}
