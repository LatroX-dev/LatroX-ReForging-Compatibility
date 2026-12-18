package net.latrox.reforging.conditions;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipFile;

public final class Compat132OfflineTest {
    public static void main(String[] args) throws Exception {
        Path source;
        try (var files = Files.list(Path.of(args[1]))) {
            source = files.filter(p -> p.getFileName().toString().matches("supplementaries-.*-neoforge.jar"))
                    .findFirst().orElseThrow();
        }
        try (var zip = new ZipFile(source.toFile())) {
            JsonObject records = NativeConditions.read(zip);
            if (records.size() != 166) throw new AssertionError("Recheck changed upstream condition set " + records.size());
            for (var entry : records.entrySet()) {
                var path = "data/" + entry.getKey().replace(':', '/');
                try (var in = zip.getInputStream(zip.getEntry(path))) {
                    var original = JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
                    if (original.remove("fabric:load_conditions") == null || !original.has("neoforge:conditions")
                            || !original.equals(entry.getValue())) throw new AssertionError("Changed native data " + path);
                }
            }
        }
        var out = new JsonObject();
        for (String name : new String[]{"justenoughbreeding", "refined-types"}) {
            try (var files = Files.list(Path.of(args[1]));
                 var zip = new ZipFile(files.filter(p -> p.getFileName().toString().startsWith(name + "-"))
                         .findFirst().orElseThrow().toFile())) {
                NativeConditions.adaptOptionalData(name.replace("-", ""), zip, out);
            }
        }
        var recipe = out.getAsJsonObject("justenoughbreeding:recipe/transformation/friendsandfoes/cow.json");
        if (!recipe.get("inputs").getAsString().equals("minecraft:shears")
                || !recipe.get("input_spawn_eggs").getAsString().equals("friendsandfoes:moobloom_spawn_egg")
                || !recipe.get("output_spawn_eggs").getAsString().equals("minecraft:cow_spawn_egg")
                || !recipe.has("neoforge:conditions") || NativeConditions.adaptTransformation(recipe)) {
            throw new AssertionError("Expected idempotent native ingredients and original mod condition");
        }
        var disk = out.getAsJsonObject("refinedtypes:advancement/storing_souls.json");
        var gate = disk.getAsJsonArray("neoforge:conditions").get(0).getAsJsonObject();
        if (!gate.get("value").equals(disk.getAsJsonObject("display").getAsJsonObject("icon").get("id"))
                || !gate.get("type").getAsString().equals("neoforge:registered")
                || NativeConditions.guardDiskAdvancement(disk)) throw new AssertionError("Missing or repeated disk guard");
        var a = JsonParser.parseString("[{'condition':'fabric:mod_loaded','modid':'a'}]");
        for (String invalid : new String[]{"[]", "null", "[{'type':'neoforge:mod_loaded','modid':'b'}]",
                "[{'type':'neoforge:tag_empty','tag':'a'}]", "[{'type':'neoforge:mod_loaded','modid':'a','extra':true}]"}) {
            if (NativeConditions.equivalent(a, JsonParser.parseString(invalid))) throw new AssertionError(invalid);
        }
        System.out.println("Verified 166 native condition trees, mismatches, the disk guard and the transformation");
    }
}
