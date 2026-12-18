package net.latrox.reforging.nutrition;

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

/** Apply to the audited inventory traversal and origin format only. */
public final class FoodInventoryPlugin implements IMixinConfigPlugin {
    private static final Map<String, String> CLASSES = Map.of(
        "client/FoodFinder", "a2e0d910eaaccc83273a0a44a1eb4b78fe7cd692bd78e94f7588668e689eb584",
        "nutrition/NutritionTable", "90d69eff13418dd20760c668396956ab337d3dd245ce8d30547accc4359992d1",
        "command/NutritionCommands", "d1c4289ba4d5cb77eead8a4d1e2caa2f81b82a1dfb3ecaad4180f18c2fe2fbc6",
        "nutrition/NutritionOrigin", "7149af7dca47f65340d594c624cb17fcca7bac38490e237b052a90f0ae41a74c"
    );

    static boolean accepts(JarContents nutrition) {
        try {
            var sha = MessageDigest.getInstance("SHA-256");
            for (var entry : CLASSES.entrySet()) {
                String path = "com/chillpavz/dynamicnutrition/" + entry.getKey() + ".class";
                if (!nutrition.containsFile(path)) return false;
                String actual = HexFormat.of().formatHex(sha.digest(nutrition.readFile(path)));
                if (!entry.getValue().equals(actual)) return false;
            }
            return true;
        } catch (IOException | NoSuchAlgorithmException ignored) {
            return false;
        }
    }

    @Override public boolean shouldApplyMixin(String target, String mixin) {
        if (!target.equals("com.chillpavz.dynamicnutrition.nutrition.NutritionTable")
                && !target.equals("com.chillpavz.dynamicnutrition.client.FoodFinder")
                && !target.equals("com.chillpavz.dynamicnutrition.command.NutritionCommands")) return false;
        var loader = FMLLoader.getCurrentOrNull();
        var mods = loader == null ? null : loader.getLoadingModList();
        var nutrition = mods == null ? null : mods.getModFileById("dynamicnutrition");
        return nutrition != null && accepts(nutrition.getFile().getContents());
    }

    @Override public void onLoad(String packageName) {}
    @Override public String getRefMapperConfig() { return null; }
    @Override public void acceptTargets(Set<String> mine, Set<String> others) {}
    @Override public List<String> getMixins() { return null; }
    @Override public void preApply(String target, ClassNode node, String name, IMixinInfo info) {}
    @Override public void postApply(String target, ClassNode node, String name, IMixinInfo info) {}
}
