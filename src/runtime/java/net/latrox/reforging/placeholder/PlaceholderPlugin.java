package net.latrox.reforging.placeholder;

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

/** Verify both the marker contract and the Tectonic wrapper before applying. */
public final class PlaceholderPlugin implements IMixinConfigPlugin {
    private static final Map<String, String> LITHOSTITCHED = Map.of(
        "dev/worldgen/lithostitched/impl/worldgen/densityfunction/marker/WrappedMarkerDensityFunction.class", "a2acb2f62e56be52fb685b7f2e1788a35039e33a2e02072143fc0f26e6fc3b74",
        "dev/worldgen/lithostitched/impl/worldgen/densityfunction/marker/MarkerFunction.class", "ca2d305a5709865631f3fc9e26dd297f803b35dd7b7e3ce0b5fdef43f2009f9e",
        "dev/worldgen/lithostitched/impl/worldgen/densityfunction/marker/MergedDensityFunction.class", "534a0ea552059d6160281a203d3343f87b2937b517e5d3f119690bc7c3a44ce2",
        "dev/worldgen/lithostitched/impl/worldgen/modifier/util/DensityFunctionInjectorHelper.class", "6f518dac3160dba4c212dda1f91166b435074add6ad12a1c834f1b0a220eda9c"
    );
    private static final Map<String, String> TECTONIC = Map.of(
        "resourcepacks/tectonic/data/tectonic/lithostitched/worldgen_modifier/remove_islands.json", "aae16dd24eb9419e188e6b01ad955f0e9f33f15aabea1dbd1db830efa9db5543"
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
        return present("lithostitched", LITHOSTITCHED) && present("tectonic", TECTONIC);
    }

    @Override public void onLoad(String packageName) {}
    @Override public String getRefMapperConfig() { return null; }
    @Override public void acceptTargets(Set<String> mine, Set<String> others) {}
    @Override public List<String> getMixins() { return null; }
    @Override public void preApply(String target, ClassNode node, String name, IMixinInfo info) {}
    @Override public void postApply(String target, ClassNode node, String name, IMixinInfo info) {}
}
