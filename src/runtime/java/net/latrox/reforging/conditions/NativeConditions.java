package net.latrox.reforging.conditions;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.zip.ZipFile;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.Mod;

/** Project dual-loader data onto NeoForge only when both condition trees agree. */
@Mod("reforging_native_conditions")
public final class NativeConditions {
    private static final String PREFIX = "data/supplementaries/";
    private static final String FABRIC = "fabric:load_conditions";
    private static final String NEO = "neoforge:conditions";
    private static final Set<String> TYPES = Set.of("recipe", "advancement", "moonlight", "supplementaries",
            "loot_table", "villager_trade", "loot_modifiers", "faucet_interactions");

    /** Called at data generation time. The pack never distributes copies of upstream data. */
    public static String data() throws IOException {
        var output = new JsonObject();
        for (String id : List.of("supplementaries", "justenoughbreeding", "refinedtypes")) {
            var file = ModList.get().getModFileById(id);
            if (file == null) continue;
            try (ZipFile jar = new ZipFile(file.getFile().getFilePath().toFile())) {
                if (id.equals("supplementaries")) read(jar).entrySet().forEach(e -> output.add(e.getKey(), e.getValue()));
                else adaptOptionalData(id, jar, output);
            }
        }
        return output.toString();
    }

    static void adaptOptionalData(String id, ZipFile jar, JsonObject output) throws IOException {
        boolean recipe = id.equals("justenoughbreeding");
        String path = recipe ? "recipe/transformation/friendsandfoes/cow.json" : "advancement/storing_souls.json";
        var entry = jar.getEntry("data/" + id + "/" + path);
        if (entry == null) return;
        try (var in = jar.getInputStream(entry)) {
            var data = JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
            if (recipe ? adaptTransformation(data) : guardDiskAdvancement(data)) output.add(id + ":" + path, data);
        }
    }

    // Only the three legacy singleton wrappers are invalid in the current ingredient codec.
    static boolean adaptTransformation(JsonObject data) {
        if (!"justenoughbreeding:transformation".equals(text(data, "type"))
                || !"friendsandfoes:moobloom".equals(text(data, "input_entity"))
                || !"minecraft:cow".equals(text(data, "output_entity"))) return false;
        boolean changed = false;
        for (String key : List.of("inputs", "input_spawn_eggs", "output_spawn_eggs")) {
            if (!(data.get(key) instanceof JsonArray values) || values.size() != 1
                    || !(values.get(0) instanceof JsonObject item) || item.size() != 1
                    || text(item, "item") == null) continue;
            data.add(key, item.get("item"));
            changed = true;
        }
        return changed;
    }

    static boolean guardDiskAdvancement(JsonObject data) {
        if (data.has(NEO) || !(data.get("display") instanceof JsonObject display)
                || !(display.get("icon") instanceof JsonObject icon)
                || !"refinedtypes:64k_soul_storage_disk".equals(text(icon, "id"))) return false;
        var condition = new JsonObject();
        condition.addProperty("type", "neoforge:registered");
        condition.addProperty("registry", "minecraft:item");
        condition.addProperty("value", text(icon, "id"));
        var conditions = new JsonArray();
        conditions.add(condition);
        data.add(NEO, conditions);
        return true;
    }

    private static String text(JsonObject data, String field) {
        var value = data.get(field);
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isString()
                ? value.getAsString() : null;
    }

    static JsonObject read(ZipFile jar) throws IOException {
        var output = new JsonObject();
        var entries = jar.entries();
        while (entries.hasMoreElements()) {
            var entry = entries.nextElement();
            String name = entry.getName();
            if (!name.startsWith(PREFIX) || !name.endsWith(".json")) continue;
            String path = name.substring(PREFIX.length());
            int slash = path.indexOf('/');
            if (slash < 1 || !TYPES.contains(path.substring(0, slash))) continue;
            String source;
            try (var in = jar.getInputStream(entry)) {
                source = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            }
            if (!source.contains(FABRIC) || !source.contains(NEO)
                    || !(source.contains("fabric:mod_loaded") || source.contains("fabric:tag_empty"))) continue;
            JsonObject data = JsonParser.parseString(source).getAsJsonObject();
            if (equivalent(data.get(FABRIC), data.get(NEO))) {
                data.remove(FABRIC);
                output.add("supplementaries:" + path, data);
            }
        }
        return output;
    }

    // Only the known condition vocabulary is translated. Flag names, mod IDs, tag IDs
    // and every additional predicate field must agree. AND/OR order may differ.
    static boolean equivalent(JsonElement fabric, JsonElement neo) {
        if (fabric == null || neo == null) return false;
        if (fabric.isJsonArray() && neo.isJsonArray()) {
            JsonArray left = fabric.getAsJsonArray();
            List<JsonElement> right = new ArrayList<>(neo.getAsJsonArray().asList());
            if (left.isEmpty() || left.size() != right.size()) return false;
            for (var item : left) {
                int i = 0;
                while (i < right.size() && !equivalent(item, right.get(i))) i++;
                if (i == right.size()) return false;
                right.remove(i);
            }
            return true;
        }
        if (!fabric.isJsonObject() || !neo.isJsonObject()) return false;
        JsonObject left = fabric.getAsJsonObject();
        JsonObject right = neo.getAsJsonObject();
        if (left.size() != right.size() || !left.has("condition") || !left.get("condition").isJsonPrimitive()
                || !right.has("type") || !right.get("type").isJsonPrimitive() || left.has("type")) return false;
        String loader = left.get("condition").getAsString();
        String expected = switch (loader) {
            case "fabric:tag_empty", "fabric:mod_loaded", "fabric:or", "fabric:and", "fabric:not" ->
                    "neoforge:" + loader.substring("fabric:".length());
            case "supplementaries:flag" -> loader;
            default -> "";
        };
        if (expected.isEmpty() || !expected.equals(right.get("type").getAsString())) return false;
        for (String key : left.keySet()) {
            if (key.equals("condition")) continue;
            if (key.equals("value") || key.equals("values")) {
                if (!equivalent(left.get(key), right.get(key))) return false;
            } else if (!left.get(key).equals(right.get(key))) return false;
        }
        return true;
    }
}
