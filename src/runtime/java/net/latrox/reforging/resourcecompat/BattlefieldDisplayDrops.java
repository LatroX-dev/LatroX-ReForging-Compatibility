package net.latrox.reforging.resourcecompat;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.loot.LootTable;

/**
 * Narrow display-only supplement for Occultism's Dimensional Battlefield JEI/EMI card of
 * {@code oritechthings:amethyst_fish}.
 *
 * Matches only the exact verified {@code pool0} Fluxite declaration encoded through
 * {@link LootTable#DIRECT_CODEC} when no overriding battlefield table and no table-level functions
 * exist. All other entities, entries, conditions, RNG state, and server drops remain untouched.
 */
public final class BattlefieldDisplayDrops {
    private static final Identifier AMETHYST_FISH_ENTITY = Identifier.parse("oritechthings:amethyst_fish");
    private static final ResourceKey<LootTable> AMETHYST_FISH_BATTLEFIELD = ResourceKey.create(
            Registries.LOOT_TABLE, Identifier.parse("occultism:battlefield/oritechthings/amethyst_fish"));
    private static final Identifier ORITECH_FLUXITE = Identifier.parse("oritech:fluxite");
    private static final Identifier CANONICAL_FLUXITE = Identifier.parse("resourceunified:fluxite_gem");

    private static final JsonElement EXPECTED_FLUXITE_POOL = JsonParser.parseString("""
            {
              "name": "pool0",
              "rolls": 1.0,
              "bonus_rolls": 0.0,
              "entries": [
                {
                  "type": "minecraft:item",
                  "name": "oritech:fluxite",
                  "conditions": [
                    {
                      "condition": "minecraft:random_chance",
                      "chance": 0.5
                    }
                  ],
                  "functions": [
                    {
                      "function": "minecraft:set_count",
                      "add": false,
                      "count": {
                        "type": "minecraft:uniform",
                        "min": 0.0,
                        "max": 1.0
                      }
                    },
                    {
                      "function": "minecraft:enchanted_count_increase",
                      "enchantment": "minecraft:looting",
                      "count": {
                        "type": "minecraft:uniform",
                        "min": 0.0,
                        "max": 1.0
                      }
                    }
                  ]
                }
              ]
            }
            """);

    private BattlefieldDisplayDrops() {}

    public static void supplementAmethystFishFluxite(
            EntityType<?> entityType,
            LivingEntity entity,
            ServerLevel level,
            List<ItemStack> drops,
            Consumer<ItemStack> addDrop) {
        if (entityType == null || entity == null || level == null || drops == null || addDrop == null) return;
        if (!AMETHYST_FISH_ENTITY.equals(BuiltInRegistries.ENTITY_TYPE.getKey(entityType))) return;
        var registries = level.getServer().reloadableRegistries();
        if (registries.getLootTable(AMETHYST_FISH_BATTLEFIELD) != LootTable.EMPTY) return;
        if (entity.getLootTable().isEmpty()) return;
        LootTable entityTable = registries.getLootTable(entity.getLootTable().get());
        supplementIfDeclared(AMETHYST_FISH_ENTITY, drops, entityTable, LootTable.EMPTY, level.registryAccess(), addDrop);
    }

    public static boolean supplementIfDeclared(
            Identifier entityId,
            List<ItemStack> drops,
            LootTable entityTable,
            LootTable battlefieldOverride,
            HolderLookup.Provider registries,
            Consumer<ItemStack> addDrop) {
        if (!AMETHYST_FISH_ENTITY.equals(entityId)
                || battlefieldOverride != LootTable.EMPTY
                || entityTable == null || entityTable == LootTable.EMPTY
                || registries == null || drops == null || addDrop == null) {
            return false;
        }
        if (containsFluxite(drops)) return false;
        var encoded = LootTable.DIRECT_CODEC
                .encodeStart(registries.createSerializationContext(JsonOps.INSTANCE), entityTable)
                .result();
        if (encoded.isEmpty() || !matchesDeclaredFluxitePool(encoded.get())) return false;
        var fluxite = BuiltInRegistries.ITEM.get(ORITECH_FLUXITE);
        if (fluxite.isEmpty()) return false;
        addDrop.accept(new ItemStack(fluxite.get().value(), 1));
        return true;
    }

    /** Exact structural match (key-order independent) against the verified pool0 Fluxite declaration. */
    public static boolean matchesDeclaredFluxitePool(JsonElement tableElement) {
        if (tableElement == null || !tableElement.isJsonObject()) return false;
        JsonObject table = tableElement.getAsJsonObject();
        if (table.has("functions") && (!table.get("functions").isJsonArray() || !table.getAsJsonArray("functions").isEmpty())) {
            return false;
        }
        if (!table.has("pools") || !table.get("pools").isJsonArray()) return false;
        for (JsonElement pool : table.getAsJsonArray("pools")) {
            if (EXPECTED_FLUXITE_POOL.equals(pool)) {
                return true;
            }
        }
        return false;
    }

    private static boolean containsFluxite(List<ItemStack> drops) {
        for (ItemStack stack : drops) {
            if (stack == null || stack.isEmpty()) continue;
            Identifier id = BuiltInRegistries.ITEM.getKey(stack.getItem());
            if (ORITECH_FLUXITE.equals(id) || CANONICAL_FLUXITE.equals(id)) return true;
        }
        return false;
    }
}
