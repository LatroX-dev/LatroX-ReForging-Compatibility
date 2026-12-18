package net.latrox.reforging.resourcecompat;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import java.io.IOException;
import java.lang.ref.WeakReference;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.configurations.OreConfiguration;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import net.minecraft.world.level.levelgen.placement.PlacementModifier;
import net.neoforged.fml.ModList;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Separate terrain-relative generation origins from JEI WorldGen's fixed-height graphs.
 * A heightmap is a reference surface, not a min/max Y distribution. */
public final class RelativeOrePlacements {
    private static final Logger LOG = LoggerFactory.getLogger("ReForgingRelativeOres");
    // Only the supported source IDs and their biome selectors are listed here.
    // The target blocks and offsets are read from live features or the installed mods.
    private static final Map<String, List<String>> SOURCES = Map.of(
            "nautec:budding_prismarine", List.of("abyssal_trench", "bioluminescent_grove"),
            "nautec:prismarine_sand_ocean", List.of(),
            "nautec:reef_budding_prismarine", List.of("prismarine_reef"),
            "nautec:reef_prismarine", List.of("prismarine_reef"),
            "nautec:vent_basalt", List.of("hydrothermal_vents"),
            "nautec:vent_magma", List.of("hydrothermal_vents"),
            "nautec:warm_ocean_budding_prismarine", List.of(),
            "terralith:mountains/misty/tuff", List.of("haze_mountain"));

    public record Origin(Identifier item, String surface, int lower, int upper) {}
    private record Snapshot(WeakReference<MinecraftServer> owner, Map<Origin, Set<Identifier>> rows) {}
    private static volatile Snapshot latest;

    private RelativeOrePlacements() {}

    public static Map<Origin, Set<Identifier>> local(MinecraftServer server) {
        Snapshot snapshot = latest;
        return server != null && snapshot != null && snapshot.owner.get() == server ? snapshot.rows : Map.of();
    }

    /** These maps are private temporary inputs of the viewer, never the biome registry. */
    public static void collect(MinecraftServer server, boolean hasOtherHandlers,
            Map<ResourceKey<Biome>, HolderSet<PlacedFeature>> ores,
            Map<ResourceKey<Biome>, HolderSet<PlacedFeature>> decorations) {
        latest = null;
        if (hasOtherHandlers) return; // Do not change the inputs of a third-party compat module.
        Map<Origin, Set<Identifier>> rows = new LinkedHashMap<>();
        Map<Holder<PlacedFeature>, Origin> inspected = new HashMap<>();
        for (var map : List.of(ores, decorations)) {
            for (var entry : map.entrySet()) {
                var kept = new ArrayList<Holder<PlacedFeature>>();
                for (var holder : entry.getValue()) {
                    String key = holder.unwrapKey().map(k -> k.identifier().toString()).orElse("");
                    Origin origin = null;
                    if (SOURCES.containsKey(key)) {
                        if (!inspected.containsKey(holder)) inspected.put(holder, live(holder.value()));
                        origin = inspected.get(holder);
                    }
                    if (origin == null) kept.add(holder);
                    else rows.computeIfAbsent(origin, unused -> new TreeSet<>()).add(entry.getKey().identifier());
                }
                if (kept.size() != entry.getValue().size()) entry.setValue(HolderSet.direct(kept));
            }
        }
        rows.replaceAll((key, biomes) -> Set.copyOf(biomes));
        latest = new Snapshot(new WeakReference<>(server), Map.copyOf(rows));
        LOG.info("Indexed {} terrain-relative placements in {} biome entries for JEI",
                inspected.values().stream().filter(java.util.Objects::nonNull).count(),
                rows.values().stream().mapToInt(Set::size).sum());
    }

    private static Origin live(PlacedFeature placed) {
        var configured = placed.feature().value();
        if (configured.feature() != Feature.ORE || !(configured.config() instanceof OreConfiguration ore)
                || ore.targetStates.isEmpty() || ore.size <= 0) return null;
        var block = ore.targetStates.getFirst().state.getBlock();
        if (ore.targetStates.stream().anyMatch(t -> t.state.getBlock() != block)) return null;
        var id = BuiltInRegistries.BLOCK.getKey(block);
        if (!BuiltInRegistries.ITEM.containsKey(id)) return null;
        try {
            var encoded = PlacementModifier.CODEC.listOf().encodeStart(JsonOps.INSTANCE, placed.placement());
            return encoded.result().map(json -> origin(id, json.getAsJsonArray())).orElse(null);
        } catch (RuntimeException malformed) {
            LOG.warn("Cannot decode terrain-relative placement for {}, retaining native viewer handling", id, malformed);
            return null;
        }
    }

    // Only support a single heightmap, optionally followed by a uniform vertical offset.
    // Ambiguous layouts, disabled counts and fixed-height placements stay with the native viewer.
    static Origin origin(Identifier item, JsonArray modifiers) {
        String surface = null;
        int low = 0, high = 0;
        boolean offset = false;
        for (var value : modifiers) {
            var modifier = value.getAsJsonObject();
            String type = modifier.get("type").getAsString();
            if (type.equals("minecraft:biome")) continue;
            if (type.equals("minecraft:heightmap") && surface == null) {
                surface = modifier.get("heightmap").getAsString();
                if (!surface.equals("OCEAN_FLOOR") && !surface.equals("OCEAN_FLOOR_WG")) return null;
            } else if (type.equals("minecraft:random_offset") && surface != null && !offset) {
                if (!modifier.has("y_spread") || !modifier.get("y_spread").isJsonObject()
                        || !modifier.has("xz_spread") || !modifier.get("xz_spread").isJsonPrimitive()
                        || modifier.get("xz_spread").getAsInt() != 0) return null;
                var y = modifier.getAsJsonObject("y_spread");
                if (!y.has("type") || !y.get("type").getAsString().equals("minecraft:uniform")) return null;
                low = y.get("min_inclusive").getAsInt();
                high = y.get("max_inclusive").getAsInt();
                if (low > high) return null;
                offset = true;
            } else if (surface != null) {
                return null;
            } else switch (type) {
                case "minecraft:in_square", "minecraft:noise_based_count" -> {}
                case "minecraft:count" -> {
                    var count = modifier.get("count");
                    if (!count.isJsonPrimitive() || count.getAsInt() < 1) return null;
                }
                case "minecraft:rarity_filter" -> {
                    if (modifier.get("chance").getAsInt() < 1) return null;
                }
                default -> { return null; }
            }
        }
        return surface == null ? null : new Origin(item, surface, low, high);
    }

    /** Remote connections do not sync placement lists. Read the mod defaults afresh, intersect
     * them with this connection's biome registry and tags, and label them as defaults in JEI. */
    public static Map<Origin, Set<Identifier>> defaults(Registry<Biome> biomes) {
        Map<Origin, Set<Identifier>> rows = new LinkedHashMap<>();
        for (var source : SOURCES.entrySet()) {
            var key = Identifier.parse(source.getKey());
            if (!ModList.get().isLoaded(key.getNamespace())) continue;
            try {
                var placed = read(key, "worldgen/placed_feature");
                var configured = Identifier.parse(placed.get("feature").getAsString());
                if (!configured.getNamespace().equals(key.getNamespace())) continue;
                var feature = read(configured, "worldgen/configured_feature");
                if (!feature.get("type").getAsString().equals("minecraft:ore")) continue;
                var config = feature.getAsJsonObject("config");
                if (config.get("size").getAsInt() <= 0) continue;
                var blocks = new TreeSet<Identifier>();
                for (var target : config.getAsJsonArray("targets")) {
                    blocks.add(Identifier.parse(target.getAsJsonObject().getAsJsonObject("state").get("Name").getAsString()));
                }
                if (blocks.size() != 1 || !BuiltInRegistries.ITEM.containsKey(blocks.first())) continue;
                Origin origin = origin(blocks.first(), placed.getAsJsonArray("placement"));
                if (origin == null) continue;
                var matching = new TreeSet<Identifier>();
                if (source.getValue().isEmpty()) {
                    var modifier = read(key, "neoforge/biome_modifier");
                    String selector = modifier.get("biomes").getAsString();
                    if (!modifier.get("type").getAsString().equals("neoforge:add_features")
                            || !modifier.get("features").getAsString().equals(source.getKey())
                            || !selector.startsWith("#")) continue;
                    var tag = TagKey.create(Registries.BIOME, Identifier.parse(selector.substring(1)));
                    for (var biome : biomes.getTagOrEmpty(tag)) {
                        biome.unwrapKey().ifPresent(b -> matching.add(b.identifier()));
                    }
                } else for (String path : source.getValue()) {
                    var id = Identifier.fromNamespaceAndPath(key.getNamespace(), path);
                    if (!biomes.containsKey(id)) continue;
                    for (var step : read(id, "worldgen/biome").getAsJsonArray("features")) {
                        if (step.getAsJsonArray().contains(new com.google.gson.JsonPrimitive(source.getKey()))) matching.add(id);
                    }
                }
                if (!matching.isEmpty()) rows.computeIfAbsent(origin, unused -> new TreeSet<>()).addAll(matching);
            } catch (IOException | RuntimeException e) {
                LOG.warn("Cannot read terrain-relative JEI defaults for {}", key, e);
            }
        }
        return rows;
    }

    private static JsonObject read(Identifier key, String directory) throws IOException {
        var contents = ModList.get().getModFileById(key.getNamespace()).getFile().getContents();
        String name = "data/" + key.getNamespace() + "/" + directory + "/" + key.getPath() + ".json";
        return JsonParser.parseString(new String(contents.readFile(name), StandardCharsets.UTF_8)).getAsJsonObject();
    }
}
