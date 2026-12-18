package net.latrox.reforging.beetooltips;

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

/** Restrict the client adapter to the reviewed Productive Bees tooltip and config classes. */
public final class TooltipPlugin implements IMixinConfigPlugin {
    private static final Map<String, String> PRODUCTIVEBEES = Map.of(
        "cy/jdkdigital/productivebees/event/EventHandler.class", "79921d41ef906fe788728289d117fe97da2b343240148d19794b686f63fe55fe",
        "cy/jdkdigital/productivebees/ProductiveBeesConfig.class", "d34606028aaf0de1fdb192d11c5f6d123bf08d4ad98c1f54c6ace33b501110cc",
        "cy/jdkdigital/productivebees/ProductiveBeesConfig$Upgrades.class", "f5e64f99dd8fd2c0dccfba2c23d53a6f83749b284e3cf91b4e54c2e2b1bbb14a"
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
        return present("productivebees", PRODUCTIVEBEES);
    }

    @Override public void onLoad(String packageName) {}
    @Override public String getRefMapperConfig() { return null; }
    @Override public void acceptTargets(Set<String> mine, Set<String> others) {}
    @Override public List<String> getMixins() { return null; }
    @Override public void preApply(String target, ClassNode node, String name, IMixinInfo info) {}
    @Override public void postApply(String target, ClassNode node, String name, IMixinInfo info) {}
}
