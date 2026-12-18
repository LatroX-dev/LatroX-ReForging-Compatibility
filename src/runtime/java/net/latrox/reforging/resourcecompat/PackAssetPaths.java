package net.latrox.reforging.resourcecompat;

import com.google.gson.Gson;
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
import java.util.zip.ZipEntry;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.resources.IoSupplier;

/** Expose known misnamed assets under valid identifiers for both discovery and direct lookups. */
public final class PackAssetPaths {
    private record Rule(String pack, String alias, int bytes, long crc, String sha256) {}
    private static final Map<String, Rule> BY_PATH;
    private static final Map<String, String> ORIGINAL;

    static {
        try (InputStream input = PackAssetPaths.class.getResourceAsStream("/reforging_asset_paths.json")) {
            if (input == null) throw new IOException("Missing asset path table");
            Map<String, Rule> loaded = new Gson().fromJson(new InputStreamReader(input, StandardCharsets.UTF_8),
                    new com.google.gson.reflect.TypeToken<Map<String, Rule>>() {}.getType());
            var original = new HashMap<String, String>();
            for (var entry : loaded.entrySet()) {
                Rule rule = entry.getValue();
                String path = entry.getKey();
                String prefix = "assets/" + rule.pack.substring(4) + "/textures/";
                if (!rule.pack.startsWith("mod/") || !path.startsWith(prefix) || !rule.alias.startsWith(prefix)
                        || path.contains("..") || rule.alias.contains("..") || rule.bytes < 1 || rule.bytes > 131072
                        || !Identifier.isValidPath(rule.alias) || Identifier.isValidPath(path)
                        || original.put(rule.alias, path) != null) {
                    throw new IOException("Invalid asset path rule for " + path);
                }
            }
            BY_PATH = Map.copyOf(loaded);
            ORIGINAL = Map.copyOf(original);
        } catch (IOException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    private PackAssetPaths() {}

    public static String listed(PackResources pack, ZipEntry entry) {
        String path = entry.getName();
        if (path.indexOf(' ') < 0 && !path.startsWith("assets/beyonddimensions/")) return path;
        Rule rule = BY_PATH.get(path);
        if (rule == null || rule.crc != entry.getCrc() || rule.bytes != entry.getSize()
                || !rule.pack.equals(pack.packId()) || pack.getRootResource(rule.alias) != null) return path;
        return verified(pack, path, rule) == null ? path : rule.alias;
    }

    public static IoSupplier<InputStream> lookup(PackResources pack, Identifier id) {
        if (!id.getPath().startsWith("textures/")) return null;
        switch (id.getNamespace()) {
            case "infinity_nexus_miner", "beyonddimensions", "starcatcher" -> {
                String path = ORIGINAL.get("assets/" + id.getNamespace() + "/" + id.getPath());
                if (path == null) return null;
                Rule rule = BY_PATH.get(path);
                return rule.pack.equals(pack.packId()) ? verified(pack, path, rule) : null;
            }
            default -> { return null; }
        }
    }

    private static IoSupplier<InputStream> verified(PackResources pack, String path, Rule rule) {
        var source = pack.getRootResource(path);
        if (source == null) return null;
        try (InputStream input = source.get()) {
            byte[] data = input.readNBytes(rule.bytes + 1);
            if (data.length != rule.bytes) return null;
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(data);
            if (!HexFormat.of().formatHex(digest).equals(rule.sha256)) return null;
            return () -> new ByteArrayInputStream(data);
        } catch (IOException ex) {
            return null;
        } catch (NoSuchAlgorithmException ex) {
            throw new AssertionError(ex);
        }
    }
}
