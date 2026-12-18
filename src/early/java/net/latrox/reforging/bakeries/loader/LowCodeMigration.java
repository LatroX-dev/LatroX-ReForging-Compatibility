package net.latrox.reforging.bakeries.loader;

import com.electronwill.nightconfig.toml.TomlFormat;
import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;
import net.neoforged.fml.jarcontents.JarContents;
import net.neoforged.fml.loading.LanguageProviderLoader;
import net.neoforged.fml.loading.moddiscovery.ModFile;
import net.neoforged.fml.loading.moddiscovery.ModFileInfo;
import net.neoforged.fml.loading.moddiscovery.ModJarMetadata;
import net.neoforged.fml.loading.moddiscovery.NightConfigWrapper;
import net.neoforged.neoforgespi.locating.IModFile;
import net.neoforged.neoforgespi.locating.IModFileReader;
import net.neoforged.neoforgespi.locating.ModFileDiscoveryAttributes;

/**
 * FML 11.0.15 explicitly discards both language arguments for lowcodefml and invokes
 * the ordinary default loader. Use the same default at descriptor parsing time.
 * Delegate any new file, format or loader to the normal discovery path.
 */
final class LowCodeMigration {
    private LowCodeMigration() {}

    private record Rule(String id, String version, String range, String jarHash, String tomlHash) {}
    private static final Map<String, Rule> RULES = Map.ofEntries(
        Map.entry("Amplified_Nether_26.2_v1.2.16.jar", new Rule("amplified_nether", "1.2.16", "[1,)", "fc49dc7f0b9e4cef665e60a97f29b5589025fb9e19b13222d9767e178093eaed", "ad23fb398c3b565923b4dbdd1038ddbd17340dfa81954c54138533931addaa75")),
        Map.entry("Nullscape_26.1.2_v1.2.20.jar", new Rule("nullscape", "1.2.20", "[1,)", "fcbf81f4a1e683242b269c1d09bf7cd274d58072ce5571c634cb8c5e8f6fe128", "0f3ec1ad8e397b76f401a213a67fda3ea32b9cb94a9bdeff43dee31743adbcc2")),
        Map.entry("Structory_26.2_v1.3.7.jar", new Rule("structory", "1.3.17", "[1,)", "e9079b2bb9bc2efb9b0f1244376488e41f8b50f25415094d8f03dc753cdfb131", "3dd327168f68a26754c34fdfb31e75f15d60461418d009fc2c8f7a16144af994")),
        Map.entry("croptopiadelight-2.0.0-26.1-26.3-neoforge.jar", new Rule("croptopiadelight", "2.0.0", "[1,)", "569da89790d7cb9d96b04e477129c9bac10dee67dc6d9b76498d6687db363af9", "9ab86e449ab896cf7ff8a9f622c4a67b72b324e11d19d621a2b7b72be01004e6")),
        Map.entry("lootintegration_townsandtowers-1.5.jar", new Rule("lootintegration_townsandtowers", "1", "[0,)", "4deb73d48eeea0d9d6dd401ecb342d840a4dffaca5c18b88fb6d4cebbda6159c", "733c0a8f660edfaac68f19ed8ad72ddf2ee4b4036d5c97ff50cf9fc4bdea0ac9")),
        Map.entry("lootintegrations_structory-1.5.jar", new Rule("lootintegrations_structory", "1", "[0,)", "648d0923a463caccab1e78b881ee84a4a1a08a4ee8fd286e3edc45bea11c2f97", "4d02e00c2d2f364eed06b98a45a35f6fd4414d3d3046f553e6e56a6cf62af019")),
        Map.entry("lootintegrations_yungs-1.6.jar", new Rule("lootintegrations_yungs", "1", "[0,)", "15e0b2b1a6e538e2e4f14c1fa9fd272e3ea45d74b0e95d50d3f707a7cef9b9be", "8185669c003e8d63c3dcfc2f37976b77f2b7135717b01903bce869c10ec14c98")),
        Map.entry("repurposed_structures_farmers_delight_compat_v8.jar", new Rule("repurposed_structures_farmers_delight_compat", "8", "[1,)", "b91c1540c430918685d4d4fa07e5a7303f81ff1f3e5e2679e4f3f431abaaae5f", "f39c103beb58fb747e47a000f94473387c7e9b331436c42344670b3ba9f96fa4")),
        Map.entry("rhino-2101.2.8-build.91.jar", new Rule("rhino", "2101.2.8-build.91", "[2,)", "1d53d962aa4dac54bcbb4f998c1845980cf194318f1d6b1580ea6ac15cce5ef3", "a9ff2418168169f0394cd9263fa105f25418fda21e1e6b69313418020d9f8d7f"))
    );
    private static boolean verified(Class<?> type, String expected) {
        try (var in = type.getResourceAsStream(type.getSimpleName()+".class")) {
            return in != null && BakeriesReader.sha(in.readAllBytes()).equals(expected);
        } catch (IOException ignored) {
            return false;
        }
    }
    private static final boolean REVIEWED =
        verified(LanguageProviderLoader.class, "1799bf642da6c6894bab27babefde3045b667aeea660fa0d381f2d602c7afad2") &&
        verified(ModFileInfo.class, "be09c717671cddf1ed759feb5456388dfabf516631593f3ba58ee4fde2676ad5");

    static IModFile read(JarContents jar, ModFileDiscoveryAttributes attrs, IModFileReader reader) throws IOException {
        var path = jar.getPrimaryPath();
        if (!REVIEWED || path == null || path.getFileName() == null) return null;
        var rule = RULES.get(path.getFileName().toString());
        if (rule == null || !Files.isRegularFile(path)) return null;
        var raw = jar.readFile("META-INF/neoforge.mods.toml");
        if (raw == null || !BakeriesReader.sha(raw).equals(rule.tomlHash())
                || !BakeriesReader.sha(Files.readAllBytes(path)).equals(rule.jarHash())) return null;
        var cfg = TomlFormat.instance().createParser().parse(new StringReader(new String(raw, StandardCharsets.UTF_8)));
        List<com.electronwill.nightconfig.core.UnmodifiableConfig> mods = cfg.get("mods");
        if (mods == null || mods.size() != 1 || !rule.id().equals(mods.getFirst().get("modId"))
                || !rule.version().equals(mods.getFirst().get("version"))
                || !"lowcodefml".equals(cfg.get("modLoader"))
                || !rule.range().equals(cfg.get("loaderVersion"))) return null;
        cfg.remove("modLoader");
        cfg.remove("loaderVersion");
        var metadata = new ModJarMetadata();
        var result = new ModFile(jar, metadata, file -> {
            var wrapper = new NightConfigWrapper(cfg.unmodifiable());
            return new ModFileInfo((ModFile)file, wrapper, wrapper::setFile);
        }, attrs.withReader(reader));
        metadata.setModFile(result);
        org.slf4j.LoggerFactory.getLogger("ReForgingDescriptors").info(
            "Migrated lowcodefml descriptor for {} {} to FML default", rule.id(), rule.version());
        return result;
    }
}
