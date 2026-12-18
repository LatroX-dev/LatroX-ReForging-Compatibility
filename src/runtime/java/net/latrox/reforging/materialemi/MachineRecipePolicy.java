package net.latrox.reforging.materialemi;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.Map;
import java.util.TreeMap;

/** Full codec payloads remain significant except explicitly reviewed display/reward fields. */
public final class MachineRecipePolicy {
    private static final Map<String, String> TYPES = Map.of(
            "energizedpower:pulverizer", "me.jddev0.ep.recipe.PulverizerRecipe",
            "energizedpower:compressor", "me.jddev0.ep.recipe.CompressorRecipe",
            "enderio:sag_milling", "com.enderio.enderio.content.machines.sag_mill.SagMillingRecipe",
            "enderio:alloy_smelting", "com.enderio.enderio.content.machines.alloy.AlloySmeltingRecipe",
            "infinity_nexus_mod:crushing", "com.Infinity.Nexus.Mod.recipe.CrusherRecipes",
            "infinity_nexus_miner:mining", "com.Infinity.Nexus.Miner.recipes.MinerRecipe",
            "oritech:fragment_forge", "rearth.oritech.init.recipes.OritechRecipe");

    private MachineRecipePolicy() {}

    public static boolean supportsClass(String className) { return TYPES.containsValue(className); }

    public static String classForType(String type) { return TYPES.get(type); }

    public static boolean supportsAnonymousPayload(String className) {
        return "com.Infinity.Nexus.Mod.recipe.CrusherRecipes".equals(className)
                || "com.Infinity.Nexus.Miner.recipes.MinerRecipe".equals(className);
    }

    public static String key(JsonElement encoded, String className) {
        if (!encoded.isJsonObject()) return null;
        JsonObject object = encoded.getAsJsonObject();
        if (!object.has("type") || !className.equals(TYPES.get(object.get("type").getAsString()))) return null;
        JsonObject copy = object.deepCopy();
        // Alloy smelting awards this XP. Other experience fields can be inputs/costs
        // (for example Soul Binding), so never remove matching names recursively.
        String type = copy.get("type").getAsString();
        if ("enderio:alloy_smelting".equals(type)) copy.remove("experience");
        // Requested display grouping also ignores these reviewed processing-time fields.
        // The selected actual recipe still shows and uses its own time and energy cost.
        // Never strip arbitrary duration, nested fuel values or explicit energy fields.
        if ("infinity_nexus_mod:crushing".equals(type)) copy.remove("duration");
        if ("oritech:fragment_forge".equals(type)) copy.remove("time");
        return canonical(copy).toString();
    }

    private static JsonElement canonical(JsonElement value) {
        if (value.isJsonObject()) {
            JsonObject result = new JsonObject();
            Map<String, JsonElement> sorted = new TreeMap<>(value.getAsJsonObject().asMap());
            sorted.forEach((key, child) -> result.add(key, canonical(child)));
            return result;
        }
        if (value.isJsonArray()) {
            JsonArray result = new JsonArray();
            value.getAsJsonArray().forEach(child -> result.add(canonical(child)));
            return result;
        }
        return value.deepCopy();
    }
}
