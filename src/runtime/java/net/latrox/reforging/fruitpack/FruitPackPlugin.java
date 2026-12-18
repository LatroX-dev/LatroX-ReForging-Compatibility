package net.latrox.reforging.fruitpack;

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

/** Bind only to the reviewed dual-pack registrar and resource layout. */
public final class FruitPackPlugin implements IMixinConfigPlugin {
    private static final Map<String, String> FABRIC_RESOURCE_LOADER_V1 = Map.of(
        "net/fabricmc/fabric/impl/resource/ResourceLoaderImpl.class", "b8f9498ee2f2a7b0dcb60bc1da21dd345190374cdd69f462d1683e7955ad2ada",
        "net/fabricmc/fabric/impl/resource/ResourceLoaderImpl$BuiltinPackResourcesEntry.class", "ab37fd708268db52b54b3e763691a8287759edf48103d0bb57062553b56e8599",
        "net/fabricmc/fabric/impl/resource/pack/ModNioPackResources.class", "521341d8d8b6ddc88d2f84ea4bf556065e4940bc3266173590510857588e5045",
        "net/fabricmc/fabric/impl/resource/pack/ModPackResourcesUtil.class", "f588c34df4c21807f83729c2af0d2cc588b6e8d0f489ee2914702bdf2ca93a79"
    );
    private static final Map<String, String> FRUITFULFUN = Map.of(
        "snownee/fruits/util/CommonProxy.class", "a6c08c93a333e4f7979535d30929c3f0f77e4560d9940575e47b7d998b3dcb22",
        "resourcepacks/farmersdelight/assets/fruitfulfun/items/citrus_cabinet.json", "dd9b90927e915352c22e87df984882dc99ef11988a4b86131d7486d54fa0d2bf",
        "resourcepacks/farmersdelight/data/fruitfulfun/recipe/citrus_cabinet.json", "b643c1fdfff4da5dbf2359ef29c62e044222b47f7207ec7476666ea24edf588e"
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
        return present("fruitfulfun", FRUITFULFUN) && present("fabric_resource_loader_v1", FABRIC_RESOURCE_LOADER_V1);
    }

    @Override public void onLoad(String packageName) {}
    @Override public String getRefMapperConfig() { return null; }
    @Override public void acceptTargets(Set<String> mine, Set<String> others) {}
    @Override public List<String> getMixins() { return null; }
    @Override public void preApply(String target, ClassNode node, String name, IMixinInfo info) {}
    @Override public void postApply(String target, ClassNode node, String name, IMixinInfo info) {}
}
