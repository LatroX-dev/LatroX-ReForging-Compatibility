package net.latrox.reforging.worldmetrics;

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

public final class SamplePlugin implements IMixinConfigPlugin {
    private static final Map<String, String> CLASSES = Map.ofEntries(
        Map.entry("me/lucko/spark/common/platform/WorldMetricsCollector.class", "3986085885056b1870db8f1628372da636f1011a742761529646a106fadc5e4a"),
        Map.entry("me/lucko/spark/common/platform/world/AsyncWorldInfoProvider.class", "c414bf293dbe48a40bc7b9c83b70796c3dff71a381ba9fe1a923e91ff88d7164"),
        Map.entry("me/lucko/spark/common/platform/world/WorldInfoProvider$CountsResult.class", "1db66ff604a0453c7bfd24c9b89de323fa8c94b5cd52b56a265809ea8c32a611"),
        Map.entry("me/lucko/spark/common/metric/Metrics.class", "91df5446cd031e43d5afac85239777c9893647221f48430a81fe1abd3b25011f"),
        Map.entry("me/lucko/spark/common/metric/MetricSeries.class", "44509498e300fe1a54b7c2156d6c75e82980495fd946d0ddc8b82fd953821048"),
        Map.entry("me/lucko/spark/common/metric/MetricSeries$WorldInfo.class", "301fdf7aad2642b21ec74d512081c2ae1d0c4859b5d613f340a3502bee72880a")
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
        return present("spark", CLASSES);
    }

    @Override public void onLoad(String packageName) {}
    @Override public String getRefMapperConfig() { return null; }
    @Override public void acceptTargets(Set<String> mine, Set<String> others) {}
    @Override public List<String> getMixins() { return null; }
    @Override public void preApply(String target, ClassNode node, String name, IMixinInfo info) {}
    @Override public void postApply(String target, ClassNode node, String name, IMixinInfo info) {}
}
