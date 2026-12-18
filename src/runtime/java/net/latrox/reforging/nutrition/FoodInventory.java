package net.latrox.reforging.nutrition;

import com.chillpavz.dynamicnutrition.nutrition.NutritionOrigin;
import com.chillpavz.dynamicnutrition.nutrition.NutritionTable;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.neoforged.fml.ModList;

/** Three utility consumables use FoodProperties only for their use animation and effects. */
public final class FoodInventory {
    private FoodInventory() {}

    static String reviewedVersion(String id) {
        return switch (id) {
            case "nautec:air_bottle" -> "2.0.35";
            case "botania:mana_bottle" -> "3.0.7";
            case "cookingforblockheads:ice_cubes" -> "26.1.2.8";
            default -> null;
        };
    }

    static boolean utility(String id, String version, int nutrition, float saturation, boolean alwaysEdible) {
        String known = reviewedVersion(id);
        return known != null && known.equals(version) && nutrition == 0 && saturation == 0 && alwaysEdible;
    }

    static boolean assigned(boolean empty, NutritionOrigin.Source source) {
        return !empty || source != NutritionOrigin.Source.NONE;
    }

    public static boolean includes(NutritionTable table, ServerLevel level, Item item) {
        if (!NutritionTable.isEdible(item)) return false;
        var id = BuiltInRegistries.ITEM.getKey(item);
        if (id == null || reviewedVersion(id.toString()) == null) return true;
        var food = item.getDefaultInstance().get(DataComponents.FOOD);
        var owner = ModList.get().getModContainerById(id.getNamespace());
        if (food == null || owner.isEmpty() || !utility(id.toString(),
                owner.get().getModInfo().getVersion().toString(),
                food.nutrition(), food.saturation(), food.canAlwaysEat())) return true;
        // Resolve through the original table in registry order. Recipe and tag inference and the
        // cache still see these ingredients. A data pack assigning one puts it back in the inventory.
        try {
            var value = level == null ? table.cached(item) : table.resolve(level, item);
            return assigned(value == null || value.isEmpty(), table.origin(item).source());
        } catch (RuntimeException unresolved) {
            // Fall back to the caller's ordinary resolution and exception handling.
            return true;
        }
    }
}
