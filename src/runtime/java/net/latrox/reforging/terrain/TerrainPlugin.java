package net.latrox.reforging.terrain;

import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.neoforged.fml.jarcontents.JarContents;
import net.neoforged.fml.loading.FMLLoader;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

/** Require the exact paired shaders, loader and render pass definitions. */
public final class TerrainPlugin implements IMixinConfigPlugin {
    private static final Map<String, String> SODIUM = Map.of(
        "net/caffeinemc/mods/sodium/client/gl/shader/ShaderLoader.class", "b708669baf018c76c6e766a011d37d406ee8e83ed44da6f228c0420e0cc9cfb7",
        "net/caffeinemc/mods/sodium/client/render/chunk/shader/ChunkShaderOptions.class", "41e818e92cb59b800183c5acf385825f5261ff39fcae4eea59a2dd7fb2d78447",
        "assets/sodium/shaders/blocks/block_layer_opaque.vsh", "2fc297f8d64f20b1f390f0b380921132334049e03f03773faf56887b8dae6cc4",
        "assets/sodium/shaders/blocks/block_layer_opaque.fsh", "75927b953c88637541bcadf3869f07f6b72bee89bc1933d1b13952fff0d82fdc"
    );
    static boolean accepts(JarContents archive, Map<String, String> classes) {
        try {
            var sha = MessageDigest.getInstance("SHA-256");
            for (var entry : classes.entrySet()) {
                String path = entry.getKey();
                if (!archive.containsFile(path)) return false;
                String actual = HexFormat.of().formatHex(sha.digest(archive.readFile(path)));
                if (!entry.getValue().equals(actual)) return false;
            }
            return true;
        } catch (IOException | NoSuchAlgorithmException ignored) {
            return false;
        }
    }

    private static boolean present(String id, Map<String, String> classes) {
        var loader = FMLLoader.getCurrentOrNull();
        var mods = loader == null ? null : loader.getLoadingModList();
        var file = mods == null ? null : mods.getModFileById(id);
        return file != null && accepts(file.getFile().getContents(), classes);
    }

    @Override public boolean shouldApplyMixin(String target, String mixin) {
        return present("sodium", SODIUM);
    }

    @Override public void onLoad(String packageName) {}
    @Override public String getRefMapperConfig() { return null; }
    @Override public void acceptTargets(Set<String> mine, Set<String> others) {}
    @Override public List<String> getMixins() { return null; }
    @Override public void preApply(String target, ClassNode node, String name, IMixinInfo info) {}
    @Override public void postApply(String target, ClassNode node, String name, IMixinInfo info) {}
}
