package net.latrox.reforging.bakeries.loader;

import com.google.gson.JsonParser;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import net.neoforged.fml.jarcontents.*;
import net.neoforged.fml.loading.moddiscovery.readers.JarModsDotTomlModFileReader;
import net.neoforged.neoforgespi.locating.*;

/** Resolve exact, already installed providers before JarJar opens older bundled copies.
 * A missing provider always keeps the original descriptor and all bundled fallbacks. */
public final class SharedLibraries implements IModFileReader, IDependencyLocator {
    private static final String META = "META-INF/jarjar/metadata.json";
    record Rule(String hostSha, String provider, String providerSha, List<String> redundant) {}
    static final Map<String, Rule> RULES = Map.ofEntries(
        Map.entry("runes-neoforge-1.3.2+26.1.2.jar", new Rule("2ebc69b184ffa3d3f9b530063552ee8f5a50fb2c9dd3b61f453670b3f3a5d72b",
                "bundle-api-neoforge-3.0.0+26.1.2.jar", "ddeb27746fbb2f9a551be666ff88e727791dadd88b216a53d543ccff5fb1ba99",
                List.of("META-INF/jars/bundle-api-3.0.0+26.1.2-neoforge.jar"))),
        Map.entry("fragmentum-neoforge-26.1-4.1.0.jar", new Rule("2160866310e4fb0e850b61d5c75de4563b40d365dc40f0598f43acb37443a073",
                "yet_another_config_lib_v3-3.9.12-26.1-neoforge.jar", "c20ae5de4b86999f5256d36b48c742a1346766b6ca15b46332103f78ccf728e3",
                List.of("META-INF/jarjar/yet-another-config-lib-3.9.3+26.1-neoforge.jar"))),
        Map.entry("starcatcher-3.3.10.2-NEOFORGE-26.1.2.jar", new Rule("1b30319e3a45c5083313a513678770483e4abda7036d31d61e20d12699feddaa",
                "selling_bin-2.0-NEOFORGE-26.1.2.jar", "13f88bb775ea25a3ecab7c8104848807e244ebdc559e82f154b3ea56677bce2e",
                List.of("META-INF/jarjar/wds-selling-bin-1.4.1-NEOFORGE-26.1.2.jar"))),
        Map.entry("immersiveoverlays-1.8.7-26.1.2-neoforge.jar", new Rule("c6a4e900597826c29642f63b5f6c43fc09d7bc41c59a7ecfbfac83be7d5c693c",
                "asphodel_api-1.4.4-26.1.2-neoforge.jar", "6bdc0229e3a700687aee9b64c2e4e56568c5050e20d6f165fed2ef8e4dc79134",
                List.of("META-INF/jarjar/asphodel-api-neoforge-1.1.3+26.1.2.jar"))),
        Map.entry("libIPN-neoforge-26.1.2-6.10.0.jar", new Rule("ac6405af304094d176fd343a33094f48a8207fdedfbe84af16009c5056666cf3",
                "kotlinforforge-6.6.0-all.jar", "bb39ca80ccd11e0fdf1c677b34ff6a37c1de043d4a9013d5ac67206722179167",
                List.of("META-INF/jarjar/kotlinx-serialization-core-jvm-1.11.0.jar", "META-INF/jarjar/kotlinx-serialization-json-jvm-1.11.0.jar")))
    );

    // Composite views bypass the FilePackResources alias in PackAssetPaths.
    static final String RADAR = "assets/starcatcher/textures/gui/fish_radar/radar animation.ase";
    static final String ALIAS = "assets/starcatcher/textures/gui/fish_radar/radar_animation_legacy.ase";
    static final class Choice {
        final Rule rule;
        volatile boolean useProvider;
        Choice(Rule rule) { this.rule = rule; }
        boolean radar() { return rule.hostSha().equals("1b30319e3a45c5083313a513678770483e4abda7036d31d61e20d12699feddaa"); }
        boolean original(String name) {
            return !(useProvider && META.equals(name)) && !(RADAR.equals(name) && radar());
        }
        boolean override(String name) { return (useProvider && META.equals(name)) || (ALIAS.equals(name) && radar()); }
    }

    private static final Map<JarContents, Choice> pending = Collections.synchronizedMap(new WeakHashMap<>());
    @Override public int getPriority() { return 1050; }

    static boolean matches(Path path, String hash) throws IOException {
        return path != null && Files.isRegularFile(path) && !Files.isSymbolicLink(path)
                && NativeMixinDescriptors.matches(path, hash);
    }

    static byte[] resolve(JarContents jar, Rule rule) throws IOException {
        var root = JsonParser.parseString(new String(jar.readFile(META), StandardCharsets.UTF_8)).getAsJsonObject();
        var rows = root.getAsJsonArray("jars");
        var missing = new HashSet<>(rule.redundant());
        for (int i = rows.size() - 1; i >= 0; i--) {
            String name = rows.get(i).getAsJsonObject().get("path").getAsString();
            if (missing.remove(name)) rows.remove(i);
        }
        if (!missing.isEmpty()) throw new IOException("Missing declared dependencies " + missing);
        return root.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static void overlay(Path dir, String path, byte[] bytes) throws IOException {
        Path file = dir.resolve(path);
        Path parent = dir;
        for (Path level : dir.relativize(file.getParent())) {
            parent = Files.createDirectory(parent.resolve(level));
            parent.toFile().deleteOnExit();
        }
        Files.write(file, bytes, StandardOpenOption.CREATE_NEW);
        file.toFile().deleteOnExit();
    }

    static JarContents view(JarContents original, Choice choice) throws IOException {
        Path dir = Files.createTempDirectory("reforging-shared-");
        dir.toFile().deleteOnExit();
        overlay(dir, META, resolve(original, choice.rule));
        if (choice.radar()) {
            if (original.containsFile(ALIAS)) throw new IOException("Radar asset alias already exists");
            overlay(dir, ALIAS, original.readFile(RADAR));
        }
        return new CompositeJarContents(List.of(original, JarContents.ofPath(dir)),
                List.of(choice::original, choice::override));
    }

    @Override public IModFile read(JarContents jar, ModFileDiscoveryAttributes attrs) {
        if (attrs.parent() != null || !(jar instanceof JarFileContents)) return null;
        Path path = jar.getPrimaryPath();
        Rule rule = RULES.get(path.getFileName().toString());
        if (rule == null) return null;
        try {
            if (!matches(path, rule.hostSha()) || !matches(path.resolveSibling(rule.provider()), rule.providerSha())) return null;
            var choice = new Choice(rule);
            var contents = view(jar, choice);
            var file = new JarModsDotTomlModFileReader().read(contents, attrs);
            if (file != null) pending.put(contents, choice);
            return file;
        } catch (IOException e) {
            org.slf4j.LoggerFactory.getLogger("ReForgingLibraries").warn("Cannot verify shared libraries for {}", path, e);
            return null;
        }
    }

    static boolean active(Path host, Rule rule, List<Path> paths) throws IOException {
        Path expected = host.resolveSibling(rule.provider());
        return paths.contains(expected) && matches(expected, rule.providerSha());
    }

    @Override public void scanMods(List<IModFile> mods, IDiscoveryPipeline pipeline) {
        var paths = mods.stream().map(IModFile::getFilePath).toList();
        for (IModFile file : mods) {
            Choice choice = pending.remove(file.getContents());
            if (choice == null) continue;
            try {
                if (!active(file.getFilePath(), choice.rule, paths)) continue;
                choice.useProvider = true;
                org.slf4j.LoggerFactory.getLogger("ReForgingLibraries").info(
                        "Using {} for {} instead of {}", choice.rule.provider(), file.getFileName(), choice.rule.redundant());
            } catch (IOException e) {
                org.slf4j.LoggerFactory.getLogger("ReForgingLibraries").warn("Keeping bundled dependencies for {}",file.getFileName(),e);
            }
        }
    }
}
