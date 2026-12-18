package net.latrox.reforging.initialization;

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

/** Match only reviewed implementations. Every integration is independently optional. */
public final class InitializationPlugin implements IMixinConfigPlugin {
    private static final Map<String, String> EASY_MOB_FARM = Map.of(
        "de/markusbordihn/easymobfarm/debug/DebugManager.class", "86090525857436be65641f71baaa229c914cf0b3d2c1d26ddab21bcc4a93cb50",
        "de/markusbordihn/easymobfarm/EasyMobFarm.class", "2181147f720acd1c2b3f8f968ac90376f54ddd0414f0fb9c4d50604e56f9fa62"
    );
    private static final Map<String, String> SUPPLEMENTARIES = Map.of(
        "net/mehvahdjukaar/supplementaries/common/items/components/ConfettiColors.class", "ea27bcceeab33f36bea46610184f195778310a2e2717590e8ee07b979c436334",
        "net/mehvahdjukaar/supplementaries/client/renderers/color/ColorHelper.class", "069c0769de21cd4cf3dacfda4c74fe0fe477af542735e4a2e1e66da67d78faf3"
    );
    private static final Map<String, String> TRASHCANS = Map.of(
        "com/supermartijn642/trashcans/compat/jei/TrashCansJEIPlugin.class", "a24b7a54ce6a2daef6ac9f432e8769c0418dfc1be69ddd433149b7c0303d7e03",
        "com/supermartijn642/trashcans/TrashCans.class", "3225bf2d043e8642f72af2365ad502c1395098c17aec9d7f7bc066dc78e19cc7"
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
        return switch (mixin) {
            case "net.latrox.reforging.initialization.mixin.FarmDebugMode" -> present("easy_mob_farm", EASY_MOB_FARM);
            case "net.latrox.reforging.initialization.mixin.ConfettiPalette" -> present("supplementaries", SUPPLEMENTARIES);
            case "net.latrox.reforging.initialization.mixin.TrashJeiId" -> present("trashcans", TRASHCANS);
            default -> false;
        };
    }

    @Override public void onLoad(String packageName) {}
    @Override public String getRefMapperConfig() { return null; }
    @Override public void acceptTargets(Set<String> mine, Set<String> others) {}
    @Override public List<String> getMixins() { return null; }
    @Override public void preApply(String target, ClassNode node, String name, IMixinInfo info) {}
    @Override public void postApply(String target, ClassNode node, String name, IMixinInfo info) {}
}
