package net.latrox.reforging.resourcecompat.alitrade;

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

/** Apply to the audited ALI page generation only. */
public final class TraderPlugin implements IMixinConfigPlugin {
    private static final Map<String, String> CLASSES = Map.of(
            "com/yanny/ali/network/AbstractServer", "5323b9b75abe6cbce440a7a10ad467dcbde019c171ed70b1f14f5f2038dfea27",
            "com/yanny/ali/plugin/Plugin", "8582886a8b74f818cea420d812807a4b5cbe9c40f18f1cdd2fa2d129fcc8780c",
            "com/yanny/ali/manager/AliServerRegistry", "e7a49bd759e6fbaad412815cab42aa4219d66b3112ac8e919f7bbee1e48c420a"
    );

    static boolean accepts(JarContents ali) {
        try {
            var sha = MessageDigest.getInstance("SHA-256");
            for (var entry : CLASSES.entrySet()) {
                String path = entry.getKey() + ".class";
                if (!ali.containsFile(path)) return false;
                String actual = HexFormat.of().formatHex(sha.digest(ali.readFile(path)));
                if (!entry.getValue().equals(actual)) return false;
            }
            return true;
        } catch (IOException | NoSuchAlgorithmException ignored) {
            return false;
        }
    }

    @Override public boolean shouldApplyMixin(String target, String mixin) {
        if (!target.equals("com.yanny.ali.network.AbstractServer")) return false;
        var loader = FMLLoader.getCurrentOrNull();
        var mods = loader == null ? null : loader.getLoadingModList();
        var ali = mods == null ? null : mods.getModFileById("ali");
        return ali != null && accepts(ali.getFile().getContents());
    }

    @Override public void onLoad(String packageName) {}
    @Override public String getRefMapperConfig() { return null; }
    @Override public void acceptTargets(Set<String> mine, Set<String> others) {}
    @Override public List<String> getMixins() { return null; }
    @Override public void preApply(String target, ClassNode node, String name, IMixinInfo info) {}
    @Override public void postApply(String target, ClassNode node, String name, IMixinInfo info) {}
}
