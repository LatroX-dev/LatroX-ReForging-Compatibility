package net.latrox.reforging.fruitful;

import com.google.gson.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.zip.ZipFile;
import net.neoforged.fml.ModList;

/** Read user-installed originals; adapt only ingredient/sound codec field conventions. */
public final class RecipeCodecAdapter {
    private static final String PREFIX = "resourcepacks/farmersdelight/data/fruitfulfun/recipe/fd/";
    private static final List<String> RECIPES = List.of(
        "cooking/honey_pomelo_tea", "cutting/chorus_fruit_pie", "cutting/citrus_log",
        "cutting/redlove_log", "salvaging/citrus_chest_boat", "salvaging/citrus_furniture",
        "salvaging/redlove_chest_boat", "salvaging/redlove_furniture");

    private RecipeCodecAdapter() {}

    public static String readOriginalJson() {
        return readArchive(ModList.get().getModFileById("fruitfulfun").getFile().getFilePath());
    }

    public static String readArchive(Path original) {
        ReForgingFruitfulFun.verifyOriginal(original);
        JsonObject result = new JsonObject();
        try (ZipFile archive = new ZipFile(original.toFile())) {
            for (String recipe : RECIPES) {
                var entry = archive.getEntry(PREFIX + recipe + ".json");
                if (entry == null) throw new IllegalStateException("Missing original Fruitful Fun recipe: " + recipe);
                JsonObject data;
                try (Reader reader = new InputStreamReader(archive.getInputStream(entry), StandardCharsets.UTF_8)) {
                    data = JsonParser.parseReader(reader).getAsJsonObject();
                }
                JsonArray ingredients = new JsonArray();
                for (JsonElement ingredient : data.getAsJsonArray("ingredients")) ingredients.add(adaptIngredient(ingredient));
                data.add("ingredients", ingredients);
                if (data.has("tool")) data.add("tool", adaptIngredient(data.get("tool")));
                if (data.has("sound") && data.get("sound").isJsonPrimitive()) {
                    JsonObject sound = new JsonObject();
                    sound.add("sound_id", data.get("sound"));
                    data.add("sound", sound);
                }
                result.add("fruitfulfun:recipe/fd/" + recipe + ".json", data);
            }
        } catch (IOException e) {
            throw new IllegalStateException("Cannot read original Fruitful Fun recipes", e);
        }
        return result.toString();
    }

    private static JsonElement adaptIngredient(JsonElement source) {
        if (source.isJsonPrimitive() && source.getAsJsonPrimitive().isString()) return source;
        if (source.isJsonArray()) {
            if (source.getAsJsonArray().isEmpty()) return source;
            return compound(source.getAsJsonArray());
        }
        if (!source.isJsonObject()) throw new IllegalArgumentException("Unexpected original ingredient shape");
        JsonObject original = source.getAsJsonObject();
        if (!original.has("fabric:type")) return original;
        String type = original.get("fabric:type").getAsString();
        if (type.equals("fabric:any")) return compound(original.getAsJsonArray("ingredients"));
        JsonObject target = original.deepCopy();
        target.remove("fabric:type");
        target.addProperty("neoforge:ingredient_type", type);
        if (type.equals("kiwi:alternatives")) {
            JsonArray options = new JsonArray();
            for (JsonElement option : original.getAsJsonArray("options")) options.add(adaptIngredient(option));
            target.add("options", options);
        } else if (!type.equals("farmersdelight:item_ability")) {
            throw new IllegalArgumentException("Unsupported original ingredient codec: " + type);
        }
        return target;
    }

    private static JsonObject compound(JsonArray original) {
        JsonObject target = new JsonObject();
        target.addProperty("neoforge:ingredient_type", "neoforge:compound");
        JsonArray children = new JsonArray();
        for (JsonElement child : original) children.add(adaptIngredient(child));
        target.add("children", children);
        return target;
    }
}
