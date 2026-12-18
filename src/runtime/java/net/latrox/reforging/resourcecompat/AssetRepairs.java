package net.latrox.reforging.resourcecompat;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Map;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.IoSupplier;

/** Apply verified resource corrections only to the original mod file with matching contents. */
public final class AssetRepairs {
    private static final String DUNGEONS = "mod/dimdungeons";
    private static final Identifier SHIPPING_BIN =
            Identifier.parse("farmingforblockheads:loot_table/gameplay/shipping_bin.json");
    private static final Rule SHIPPING_CONTEXT = new Rule("mod/farmingforblockheads",
            "a1e9e3920644d16c7cc665a3f6b93f1feef45727f325152490263190a4fa1cfc", 664, null, null, null);
    // Only the original block tag from Botania Revived 3.0.7 declares the same optional block as mandatory.
    private static final Rule BOTANIA_AXE = new Rule("mod/botania",
            "a2aba3bcefb50ffd28106d97d7f9f54504da5c830f6fdab37bc9d20d8e58807e", 13042, null, null, null);
    private static final Map<Identifier, Rule> RULES = load();

    private AssetRepairs() {}

    private static Map<Identifier, Rule> load() {
        var rules = new HashMap<Identifier, Rule>();
        try (InputStream in = AssetRepairs.class.getResourceAsStream("/reforging_asset_repairs.json")) {
            if (in == null) throw new IOException("Missing asset repair table");
            var root = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
            for (var entry : root.entrySet()) {
                var id = Identifier.parse(entry.getKey());
                var row = entry.getValue().getAsJsonObject();
                // This mod also declares appbot, so NeoForge exposes their asset pack under both IDs.
                String pack = id.getNamespace().equals("appliedbotanicalmachinery")
                        ? "mod/appliedbotanicalmachinery,appbot" : "mod/" + id.getNamespace();
                var rule = new Rule(pack, row.get("sha256").getAsString(),
                        row.get("bytes").getAsInt(), row.getAsJsonObject("slots"), row.getAsJsonArray("lines"),
                        row.getAsJsonObject("base"));
                if (rule.size <= 0 || rule.size > 1048576 || (rule.slots == null ? 0 : 1)
                                + (rule.base == null ? 0 : 1) + (rule.lines == null ? 0 : 1) != 1
                        || (rule.base != null && !validBase(id, rule.base))
                        || (rule.slots != null && !(id.getPath().startsWith("models/") && id.getPath().endsWith(".json")))
                        || (rule.lines != null && !id.getPath().endsWith(".md"))) {
                    throw new IOException("Invalid asset repair rule for " + id);
                }
                rules.put(id, rule);
            }
        } catch (IOException | RuntimeException e) {
            LogUtils.getLogger().error("Could not load ReForging asset corrections", e);
            return Map.of();
        }
        // Only the original English pages from Dimensional Dungeons 221 have these stale recipe IDs.
        String guide = "dimdungeons:patchouli_books/guide_book/en_us/entries/";
        rules.put(Identifier.parse(guide + "basic_keys.json"), new Rule(DUNGEONS,
                "964f9941695000fcc13d3fe460c34e941e50ae9375b88d267a9e2eca62d62566", 1743, null, null, null));
        rules.put(Identifier.parse(guide + "basic_portals.json"), new Rule(DUNGEONS,
                "33fffb40bb3a630b4323bfdf8584c4945c572c440aa8fba4feeb40ecd9901a3f", 1558, null, null, null));
        rules.put(Identifier.parse(guide + "artifact_homeward_pearl.json"), new Rule(DUNGEONS,
                "446584411b88a487957d0894e6ba5c6055e34c602699430af71979eaca62d7ae", 536, null, null, null));
        rules.put(Identifier.parse("minecraft:tags/block/mineable/axe.json"), BOTANIA_AXE);
        return Map.copyOf(rules);
    }

    private static boolean validBase(Identifier id, JsonObject base) {
        var path = base.getAsJsonArray("path");
        var key = path.get(path.size() - 1).getAsString();
        if (key.equals("parent")) {
            return path.size() == 1 && id.toString().equals("botania:models/block/alfsteel_backpack.json");
        }
        return key.equals("base") && id.getPath().startsWith("items/") && id.getPath().endsWith(".json");
    }

    public static IoSupplier<InputStream> wrap(Identifier id, String packId, IoSupplier<InputStream> original) {
        Rule rule = SHIPPING_BIN.equals(id) && ShippingContext.registered() ? SHIPPING_CONTEXT : RULES.get(id);
        if (rule == null || !rule.packId.equals(packId)) return original;
        return () -> rule.open(original);
    }

    private record Rule(String packId, String sha256, int size, JsonObject slots, JsonArray lines, JsonObject base) {
        InputStream open(IoSupplier<InputStream> original) throws IOException {
            byte[] data;
            try (InputStream stream = original.get()) {
                data = stream.readNBytes(size + 1);
            }
            if (data.length > size) return original.get();
            if (data.length != size || !sha256.equals(digest(data))) return new ByteArrayInputStream(data);
            String input = new String(data, StandardCharsets.UTF_8);
            String output;
            if (this == BOTANIA_AXE) {
                output = input.replace("    \"botania:alfsteel_spreader\",\n", "");
            } else if (DUNGEONS.equals(packId)) {
                output = input.replace("dimdungeons:recipe_item_blank_key", "dimdungeons:item_portal_key")
                        .replace("dimdungeons:recipe_block_gilded_portal", "dimdungeons:block_gilded_portal")
                        .replace("dimdungeons:recipe_block_portal_keyhole", "dimdungeons:block_portal_keyhole")
                        .replace("dimdungeons:recipe_item_homeward_pearl", "dimdungeons:item_homeward_pearl");
            } else if (this == SHIPPING_CONTEXT) {
                JsonObject table = JsonParser.parseString(input).getAsJsonObject();
                if (!"minecraft:generic".equals(table.get("type").getAsString())) return new ByteArrayInputStream(data);
                table.addProperty("type", ShippingContext.ID.toString());
                output = table.toString();
            } else {
                output = lines != null ? repairPage(input) : repairModel(input);
            }
            return new ByteArrayInputStream(output.getBytes(StandardCharsets.UTF_8));
        }

        private String repairModel(String input) {
            JsonObject model = JsonParser.parseString(input).getAsJsonObject();
            if (base != null) {
                JsonElement current = model;
                var path = base.getAsJsonArray("path");
                for (int i = 0; i + 1 < path.size(); i++) {
                    var key = path.get(i).getAsJsonPrimitive();
                    current = key.isNumber() ? current.getAsJsonArray().get(key.getAsInt())
                            : current.getAsJsonObject().get(key.getAsString());
                }
                var renderer = current.getAsJsonObject();
                String field = path.get(path.size() - 1).getAsString();
                if (!base.get("from").equals(renderer.get(field))) return input;
                renderer.add(field, base.get("to"));
                return model.toString();
            }
            if (!model.has("textures")) model.add("textures", new JsonObject());
            JsonObject textures = model.getAsJsonObject("textures");
            slots.entrySet().forEach(entry -> textures.add(entry.getKey(), entry.getValue()));
            return model.toString();
        }

        private String repairPage(String input) {
            // Only redundant item_ids lines in the YAML header. Keep the original page and navigation.
            String[] rows = input.split("(?<=\\n)", -1);
            for (var line : lines) rows[line.getAsInt()] = "";
            return String.join("", rows);
        }

        private static String digest(byte[] data) {
            try {
                return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
            } catch (NoSuchAlgorithmException impossible) {
                throw new AssertionError(impossible);
            }
        }
    }
}
