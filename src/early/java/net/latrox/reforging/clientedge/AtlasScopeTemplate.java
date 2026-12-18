package net.latrox.reforging.clientedge;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;

/** Only Nautec's exactly reviewed block-atlas definition is changed, in memory. */
public final class AtlasScopeTemplate {
    public static JsonElement adjust(JsonElement input, String pack, String atlas) {
        if (!"mod/nautec".equals(pack) || !"minecraft:blocks".equals(atlas)) return input;
        String fingerprint;
        try {
            fingerprint = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(input.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
        if (!"2d0409e4cb8cbdef63a782ba0e74d21a8945f7fe6ddbbd89d6e0691c9f776560".equals(fingerprint)) return input;
        JsonObject adjusted = input.getAsJsonObject().deepCopy();
        for (JsonElement element : adjusted.getAsJsonArray("sources")) {
            JsonObject source = element.getAsJsonObject();
            if ("directory".equals(source.get("type").getAsString())
                    && source.has("source") && "entity".equals(source.get("source").getAsString())
                    && source.has("prefix") && "entity/".equals(source.get("prefix").getAsString())) {
                source.addProperty("type", "neoforge:namespaced_directory");
                source.addProperty("namespace", "nautec");
            }
        }
        return adjusted;
    }
}
