package net.latrox.reforging.graphics;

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

/** Resolve only the reviewed client model formats. */
public final class GeometryPlugin implements IMixinConfigPlugin {
    static final Map<String, String> PETS = Map.of(
        "com/arcadia/pets/client/model/PurchasedGeometry.class", "31d4a57944f500d66e6c921380332a72ebdf6543e838a874394bcd657d38e9c6",
        "com/arcadia/pets/client/model/PurchasedGeometry$QuadRecorder.class", "ffa1bcab74e618149a6ccdca3f4fae3d21ab5b9d51345476bbc84c060cbfafb3"
    );

    static final Map<String, String> BAGS = Map.of(
        "net/p3pp3rf1y/sophisticatedbackpacks/client/render/ClientBackpackShapeProvider.class", "03995be18638cd9227051e516a03e6910ef3ef223728efbe43f78cc2567a864b",
        "net/p3pp3rf1y/sophisticatedbackpacks/client/render/BackpackBlockModel$BlockStateModel.class", "cd27c9234b5ac5a21ec04f5761f560e5591ee4596b334f9bc620c64646fd68ce",
        "net/p3pp3rf1y/sophisticatedbackpacks/backpack/BackpackShapes.class", "30fee5b9c63f10c5b3471d13e721908ff6814b4b36bd6e9677fc9e9b8d786a59",
        "net/p3pp3rf1y/sophisticatedbackpacks/backpack/BackpackShapes$JsonModelShapeProvider.class", "bd6f87883d55effcee83484742756e9c0b61baf6ed0b606b32c16b934b2b990e",
        "net/p3pp3rf1y/sophisticatedbackpacks/backpack/BackpackShapes$ResourceManagerModelJsonSource.class", "c613a7ed5e1f072e5b44622dcd8f17e5c6c929403c1526bd990d70b02a2675bc",
        "net/p3pp3rf1y/sophisticatedbackpacks/backpack/BackpackShapeHelper.class", "37ff7c2614c8c06a497d57d018a0958cb05fa1ffc8cd0635d7c3264b338e825c"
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
        return switch (target) {
            case "com.arcadia.pets.client.model.PurchasedGeometry" -> present("arcadia_pets", PETS);
            case "net.p3pp3rf1y.sophisticatedbackpacks.client.render.ClientBackpackShapeProvider",
                 "net.p3pp3rf1y.sophisticatedbackpacks.backpack.BackpackShapes" -> present("sophisticatedbackpacks", BAGS);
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
