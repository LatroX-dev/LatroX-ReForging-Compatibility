package net.latrox.reforging.terrain;

import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.HexFormat;

/** Keep the varying only for passes that actually perform alpha testing. */
public final class MaterialInterface {
    private static final String VERTEX = "2fc297f8d64f20b1f390f0b380921132334049e03f03773faf56887b8dae6cc4";
    private static final String FRAGMENT = "75927b953c88637541bcadf3869f07f6b72bee89bc1933d1b13952fff0d82fdc";
    private MaterialInterface() {}

    private static String guarded(String source, String line) {
        return source.replace(line, "#ifdef USE_FRAGMENT_DISCARD\n" + line + "\n#endif");
    }

    public static String select(String id, String source) {
        boolean vertex = id.equals("sodium:blocks/block_layer_opaque.vsh");
        if (!vertex && !id.equals("sodium:blocks/block_layer_opaque.fsh")) return source;
        try {
            var bytes = MessageDigest.getInstance("SHA-256").digest(source.getBytes(StandardCharsets.UTF_8));
            if (!HexFormat.of().formatHex(bytes).equals(vertex ? VERTEX : FRAGMENT)) return source;
        } catch (NoSuchAlgorithmException ignored) {
            return source;
        }
        if (!vertex) return guarded(source, "flat in uint v_Material;");
        return guarded(guarded(source, "flat out uint v_Material;"), "    v_Material = _material_params;");
    }
}
