package net.latrox.reforging.bakeries.loader;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.*;

import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.function.Predicate;

import net.neoforged.fml.jarcontents.*;
import net.neoforged.fml.loading.FMLLoader;
import net.neoforged.fml.loading.moddiscovery.readers.JarModsDotTomlModFileReader;
import net.neoforged.neoforgespi.locating.*;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;

/**
 * On this native-name distribution Mixin does not translate selectors. Some builds still
 * declare their old annotation-processor output, although no such map is distributed.
 * Only adapt the descriptor bytes requested by FML. Preserve resource URLs, manifests,
 * the original files, every selector, and every mapping that actually exists.
 */
public final class NativeMixinDescriptors implements IDependencyLocator {
    private static final JsonObject RULES = readRules();
    private record Pending(JarContents source, Path directory, JsonObject rules) {}
    private static final Map<JarContents,Pending> pending = new IdentityHashMap<>();
    private static final Set<String> found = new HashSet<>();
    private static final Set<String> referenced = references();

    private static Set<String> references() {
        var all = new HashSet<String>();
        for (var jar : RULES.entrySet()) {
            for (var pair : jar.getValue().getAsJsonObject().getAsJsonObject("configs").entrySet()) {
                var rule = pair.getValue().getAsJsonObject();
                String ref = rule.get("ref").getAsString();
                if (!ref.isEmpty()) all.add(ref);
                for (var target : rule.getAsJsonObject("optional").entrySet()) all.add(target.getValue().getAsString()+".class");
            }
        }
        return Set.copyOf(all);
    }

    public NativeMixinDescriptors() {}
    @Override public int getPriority(){ return LOWEST_SYSTEM_PRIORITY; }

    @Override public void scanMods(List<IModFile> mods, IDiscoveryPipeline pipeline) {
        // Resolve optional integration targets only after the nested dependencies have been located.
        // FML hands every dependency locator the same initial list. Include JarJar readers
        // invoked after that list was frozen, and keep every observed optional target.
        Map<JarContents, Pending> tasks;
        Set<String> seen;
        synchronized(pending) {
            tasks = new IdentityHashMap<>(pending);
            pending.clear();
            seen = Set.copyOf(found);
            found.clear();
        }
        for (var pair : tasks.entrySet()) {
            var task = pair.getValue();
            var adapted = new HashMap<String, byte[]>();
            for (var name: task.rules.keySet()) {
                if (!name.matches("[A-Za-z0-9._+-]+[.]json")) continue;
                try {
                    byte[] raw=task.source.readFile(name);
                    byte[] fixed=adapt(task.source,name,raw,task.rules.getAsJsonObject(name),
                        key -> seen.contains(key) || mods.stream().anyMatch(f -> f.getContents().containsFile(key))
                          || NativeMixinDescriptors.class.getClassLoader().getResource(key)!=null);
                    if (fixed!=raw) {
                        Path file=task.directory.resolve(name);
                        Files.write(file,fixed,StandardOpenOption.CREATE_NEW);
                        file.toFile().deleteOnExit();
                        adapted.put(name, fixed);
                    }
                } catch (IOException e) { throw new UncheckedIOException(e); }
            }
            DescriptorPackProvider.register(pair.getKey(), task.source, task.directory, adapted);
        }

    }

    private static JsonObject readRules() {
        try (var in = NativeMixinDescriptors.class.getResourceAsStream("/reforging-native-mixins.json")) {
            return JsonParser.parseReader(new InputStreamReader(Objects.requireNonNull(in), StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (IOException e) { throw new UncheckedIOException(e); }
    }

    private record View(Path directory, CompositeJarContents contents) {}

    private static View view(JarContents jar, JsonObject entry) throws IOException {
        Path dir=Files.createTempDirectory("reforging-mixins-");
        dir.toFile().deleteOnExit();
        var names = Set.copyOf(entry.getAsJsonObject("configs").keySet());
        var view = new CompositeJarContents(List.of(jar,JarContents.ofPath(dir)),
                Arrays.asList(null, (JarContents.PathFilter) names::contains));
        return new View(dir,view);
    }

    // Bakeries needs its own TOML reader. Retain the same reader and limit the overlay to its descriptor.
    static JarContents bakeryContents(JarContents jar) throws IOException {
        var loader = FMLLoader.getCurrentOrNull();
        if (!(jar instanceof JarFileContents) || loader == null || !loader.isProduction()
                || !"26.1.2".equals(loader.getVersionInfo().mcVersion())) return jar;
        var entry = RULES.getAsJsonObject(jar.getPrimaryPath().getFileName().toString());
        if (entry == null || !BakeriesReader.ORIGINAL_SHA.equals(entry.get("sha").getAsString())) return jar;
        var view = view(jar,entry);
        synchronized (pending) {
            pending.put(view.contents(),new Pending(jar,view.directory(),entry.getAsJsonObject("configs")));
        }
        return view.contents();
    }

    static IModFile read(JarContents jar, ModFileDiscoveryAttributes attrs) throws IOException {
        if (attrs.parent()!=null) {
            synchronized(pending) {
                for (String key : referenced) if (jar.containsFile(key)) found.add(key);
            }
        }
        var path = jar.getPrimaryPath();
        if (path == null || path.getFileName() == null) return null;
        var entry = RULES.getAsJsonObject(path.getFileName().toString());
        if (entry == null || !Files.isRegularFile(path)) return null;
        var loader = FMLLoader.getCurrentOrNull();
        if (loader == null || !loader.isProduction() || !"26.1.2".equals(loader.getVersionInfo().mcVersion())) return null;
        if (!matches(path,entry.get("sha").getAsString())) return null;
        if (!(jar instanceof JarFileContents)) return null;
        var overlay = view(jar,entry);
        var dir = overlay.directory();
        var view = overlay.contents();
        if (entry.getAsJsonObject("configs").has("fabric.mod.json")) {
            // Preserve Launchpad's class tweaker, entrypoint and dependency handling.
            final IModFileReader reader;
            try {
                reader = Class.forName("org.sinytra.launchpad.service.FabricModJsonFileReader")
                        .asSubclass(IModFileReader.class).getConstructor().newInstance();
            } catch (ClassNotFoundException missing) { return null; }
            catch (ReflectiveOperationException e) { throw new IOException(e); }
            String name="fabric.mod.json";
            var bytes=adapt(jar,name,jar.readFile(name),entry.getAsJsonObject("configs").getAsJsonObject(name), key->true);
            Path file=dir.resolve(name);
            Files.write(file,bytes,StandardOpenOption.CREATE_NEW);
            file.toFile().deleteOnExit();
            var result=reader.read(view,attrs);
            if(result!=null) DescriptorPackProvider.register(view,jar,dir,Map.of(name,bytes));
            return result;
        }
        var file = ClumpsUpdates.INSTANCE.read(view, attrs);
        if (file == null) file = new JarModsDotTomlModFileReader().read(view,attrs);
        if (file!=null) {
            synchronized(pending) { pending.put(view,new Pending(jar,dir,entry.getAsJsonObject("configs"))); }
        }
        return file;
    }

    static boolean matches(Path path, String expected) throws IOException {
        try (InputStream in = Files.newInputStream(path)) {
            var hash = MessageDigest.getInstance("SHA-256");
            new DigestInputStream(in, hash).transferTo(OutputStream.nullOutputStream());
            return expected.equals(HexFormat.of().formatHex(hash.digest()));
        } catch (NoSuchAlgorithmException e) { throw new AssertionError(e); }
    }

    // A mixin targeting multiple classes must never lose a working integration.
    private static boolean soleTarget(byte[] data, String target) {
        if (data == null) return false;
        var node = new ClassNode();
        new ClassReader(data).accept(node, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        if (node.invisibleAnnotations == null) return false;
        List<String> names = new ArrayList<>();
        for (var annotation : node.invisibleAnnotations) {
            if (!annotation.desc.equals("Lorg/spongepowered/asm/mixin/Mixin;")) continue;
            for (int i=0; i<annotation.values.size(); i+=2) {
                if (!Set.of("value","targets").contains(annotation.values.get(i))) continue;
                if (!(annotation.values.get(i+1) instanceof List<?> list)) return false;
                for (Object value : list)
                    names.add(value instanceof Type type ? type.getInternalName() : value.toString().replace('.', '/'));
            }
        }
        return names.equals(List.of(target));
    }

    static byte[] adapt(JarContents jar, String name, byte[] raw, JsonObject rule, Predicate<String> exists) throws IOException {
        if (raw == null || rule == null || !BakeriesReader.sha(raw).equals(rule.get("sha").getAsString())) return raw;
        String text = new String(raw, StandardCharsets.UTF_8);
        if (name.equals("mixins.transmog.common.json")) text = text.replace("\"PlayerMixin\",", "\"PlayerMixin\"");
        var config = JsonParser.parseString(text).getAsJsonObject();
        if (name.equals("fabric.mod.json") && rule.has("version")
                && "fruitfulfun".equals(config.get("id").getAsString())
                && "${version}".equals(config.get("version").getAsString())) {
            config.addProperty("version",rule.get("version").getAsString());
            return config.toString().getBytes(StandardCharsets.UTF_8);
        }
        String ref = rule.get("ref").getAsString();
        boolean nativeNames = !ref.isEmpty() && config.has("refmap") && ref.equals(config.get("refmap").getAsString()) && !exists.test(ref);
        if (nativeNames) config.remove("refmap");
        var optional = rule.getAsJsonObject("optional");
        int omitted = 0;
        for (String section : List.of("mixins", "client", "server")) {
            if (!config.has(section) || optional.size()==0) continue;
            var members = config.getAsJsonArray(section);
            for (int i=members.size()-1; i>=0; i--) {
                String member = members.get(i).getAsString();
                if (!optional.has(member)) continue;
                String target = optional.get(member).getAsString();
                if (exists.test(target+".class")) continue;
                String file = (config.get("package").getAsString()+"."+member).replace('.','/')+".class";
                if (soleTarget(jar.readFile(file),target)) {
                    members.remove(i);
                    omitted++;
                }
            }
        }
        // Preserve client accessors on the client and avoid resolving client classes on a dedicated server.
        int moved = 0;
        if (rule.has("clientOnly")) {
            for (var pair : rule.getAsJsonObject("clientOnly").entrySet()) {
                var member = new com.google.gson.JsonPrimitive(pair.getKey());
                String target = pair.getValue().getAsString();
                String file = (config.get("package").getAsString()+"."+pair.getKey()).replace('.','/')+".class";
                if (!target.startsWith("net/minecraft/client/") || !soleTarget(jar.readFile(file), target)) continue;
                if (!config.getAsJsonArray("mixins").remove(member)) continue;
                if (!config.has("client")) config.add("client", new com.google.gson.JsonArray());
                config.getAsJsonArray("client").add(member);
                moved++;
            }
        }
        boolean delegate = rule.has("plugin") && rule.get("plugin").equals(config.get("plugin"))
                && (nativeNames || (ref.isEmpty() && !config.has("refmap")));
        if (delegate) config.addProperty("plugin",
                "net.latrox.reforging.resourcecompat.bridge.NativePlugin$" + rule.get("adapter").getAsString());
        if (!nativeNames && !delegate && omitted==0 && moved==0) return raw;
        org.slf4j.LoggerFactory.getLogger("ReForgingNativeMixins").info(
            "Verified native descriptor {} (unneeded mapping declaration removed={}, absent single targets={}, client-only accessors={})", name,nativeNames,omitted,moved);
        return config.toString().getBytes(StandardCharsets.UTF_8);
    }
}
