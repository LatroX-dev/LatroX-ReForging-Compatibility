package net.latrox.reforging.bakeries.loader;

import com.electronwill.nightconfig.toml.TomlFormat;
import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import net.neoforged.fml.jarcontents.JarContents;
import net.neoforged.fml.loading.FMLConfig;
import net.neoforged.fml.loading.moddiscovery.ModFile;
import net.neoforged.fml.loading.moddiscovery.ModFileInfo;
import net.neoforged.fml.loading.moddiscovery.ModJarMetadata;
import net.neoforged.fml.loading.moddiscovery.NightConfigWrapper;
import net.neoforged.neoforgespi.locating.IModFile;
import net.neoforged.neoforgespi.locating.IModFileReader;
import net.neoforged.neoforgespi.locating.ModFileDiscoveryAttributes;
import org.slf4j.LoggerFactory;

/**
 * The published Clumps 26.1.2.1 descriptor points at a text response. Its author
 * also publishes this exact NeoForge release to Modrinth project Wnxd13zP.
 * FML remains responsible for all requests, version comparisons and reporting.
 */
final class ClumpsUpdates implements IModFileReader {
    static final ClumpsUpdates INSTANCE = new ClumpsUpdates();
    private static final String JAR = "Clumps-neoforge-26.1.2-26.1.2.1.jar";
    private static final String SHA = "7080b16dca245055244920f0ff08fe6929ab6a07fea13809d0ed2a6a119bd4d6";
    private static final String CLASS = "com/blamejared/clumps/Clumps.class";
    private static final String CLASS_SHA = "65d4eb4dd9f83b16841f87e0abcc3685828ff9d9abedd937d742f7a71afc2053";
    private static final String TOML = "META-INF/neoforge.mods.toml";
    private static final String TOML_SHA = "6863efacb1818345d8beea5a1c33f991f5ba99c1d62b8ab2ea242da711a0d67c";
    private static final String ORIGINAL = "https://updates.blamejared.com/get?n=clumps&gv=26.1.2&ml=neoforge";
    private static final String MODRINTH = "https://api.modrinth.com/updates/Wnxd13zP/forge_updates.json?neoforge=only";

    private ClumpsUpdates() {}

    @Override public String toString() { return "ReForging Clumps update metadata"; }

    // Called after the existing production, Minecraft version and archive checks.
    // Use the same composite view so that mixin descriptor handling is preserved.
    @Override public IModFile read(JarContents view, ModFileDiscoveryAttributes attrs) {
        var path = view.getPrimaryPath();
        if (path == null || path.getFileName() == null || !JAR.equals(path.getFileName().toString())
                || attrs.parent() != null || !FMLConfig.getBoolConfigValue(FMLConfig.ConfigValue.VERSION_CHECK)) {
            return null;
        }
        try {
            if (!Files.isRegularFile(path) || !NativeMixinDescriptors.matches(path, SHA)) return null;
            byte[] cls = view.readFile(CLASS);
            if (cls == null || !CLASS_SHA.equals(BakeriesReader.sha(cls))) return null;
            byte[] descriptor = view.readFile(TOML);
            if (descriptor == null || !TOML_SHA.equals(BakeriesReader.sha(descriptor))) return null;
            String text = new String(descriptor, StandardCharsets.UTF_8);
            String key = "updateJSONURL = \"" + ORIGINAL + "\"";
            if (!text.contains(key) || text.indexOf(key) != text.lastIndexOf(key)) return null;
            var config = TomlFormat.instance().createParser().parse(
                    new StringReader(text.replace(key, "updateJSONURL = \"" + MODRINTH + "\""))).unmodifiable();
            var metadata = new ModJarMetadata();
            var result = new ModFile(view, metadata, file -> {
                var wrapper = new NightConfigWrapper(config);
                return new ModFileInfo((ModFile) file, wrapper, wrapper::setFile);
            }, attrs.withReader(this));
            metadata.setModFile(result);
            LoggerFactory.getLogger(ClumpsUpdates.class).info(
                    "[ReForging] Clumps 26.1.2.1 update checks use the author's NeoForge feed {} instead of {}",
                    MODRINTH, ORIGINAL);
            return result;
        } catch (IOException unavailable) {
            return null;
        }
    }
}
