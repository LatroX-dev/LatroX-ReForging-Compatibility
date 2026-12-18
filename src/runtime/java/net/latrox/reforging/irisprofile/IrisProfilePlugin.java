package net.latrox.reforging.irisprofile;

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

/** The index is meaningful only for the exact selection code and enum definitions reviewed. */
public final class IrisProfilePlugin implements IMixinConfigPlugin {
    private static final Map<String, String> CLASSES = Map.of(
        "pipeline/programs/ShaderKey", "3449a894b4a4fd815784caaa648a7f89b01a2c0bd79b1bb89af0ed5cc13ea7f0",
        "shaderpack/loading/ProgramId", "e7916cf9a8a01ebf0ae84f096053018203952360356b8ab4dc3ba1c89f4b1589",
        "gl/blending/AlphaTest", "be9da578ceb782547b7a60d753eca43cdf884fdb9bd68bade41b99978e1576dc",
        "gl/blending/AlphaTestFunction", "ccc42427037fe4fe4afd1e1e1704c474871397ba5dba88b667770376995ac794"
    );

    static boolean accepts(JarContents iris) {
        try {
            var sha = MessageDigest.getInstance("SHA-256");
            for (var entry : CLASSES.entrySet()) {
                String path = "net/irisshaders/iris/" + entry.getKey() + ".class";
                if (!iris.containsFile(path)) return false;
                String actual = HexFormat.of().formatHex(sha.digest(iris.readFile(path)));
                if (!entry.getValue().equals(actual)) return false;
            }
            return true;
        } catch (IOException | NoSuchAlgorithmException ignored) {
            return false;
        }
    }

    @Override public boolean shouldApplyMixin(String target, String mixin) {
        if (!"net.irisshaders.iris.pipeline.programs.ShaderKey".equals(target)) return false;
        var loader = FMLLoader.getCurrentOrNull();
        var mods = loader == null ? null : loader.getLoadingModList();
        var iris = mods == null ? null : mods.getModFileById("iris");
        return iris != null && accepts(iris.getFile().getContents());
    }

    @Override public void onLoad(String packageName) {}
    @Override public String getRefMapperConfig() { return null; }
    @Override public void acceptTargets(Set<String> mine, Set<String> others) {}
    @Override public List<String> getMixins() { return null; }
    @Override public void preApply(String target, ClassNode node, String name, IMixinInfo info) {}
    @Override public void postApply(String target, ClassNode node, String name, IMixinInfo info) {}
}
