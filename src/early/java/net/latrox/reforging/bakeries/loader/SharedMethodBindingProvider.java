package net.latrox.reforging.bakeries.loader;

import java.io.IOException;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Set;
import net.neoforged.fml.jarcontents.JarContents;
import net.neoforged.fml.loading.FMLLoader;
import net.neoforged.neoforgespi.transformation.ClassProcessor;
import net.neoforged.neoforgespi.transformation.ClassProcessorIds;
import net.neoforged.neoforgespi.transformation.ClassProcessorProvider;
import net.neoforged.neoforgespi.transformation.ProcessorName;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.tree.ClassNode;

/** Share identical public methods between two mixins targeting the same Minecraft type. */
public final class SharedMethodBindingProvider implements ClassProcessorProvider {
    record Source(String id, String jar, String config, String configSha, String type, String typeSha) {
        JarContents contents(FMLLoader loader) {
            var info = loader.getLoadingModList().getModFileById(id);
            if (info == null || info.getFile().getMixinConfigs().stream().noneMatch(c -> config.equals(c.config()))) {
                return null;
            }
            return info.getFile().getContents();
        }

        // Check the effective descriptor including any native-name / side corrections.
        byte[] verified(JarContents view) throws IOException {
            if (view == null) return null;
            var files = view.getContentRoots().stream().filter(Files::isRegularFile).toList();
            if (files.size() != 1 || !NativeMixinDescriptors.matches(files.getFirst(), jar)) return null;
            var descriptor = view.readFile(config);
            if (descriptor == null || !configSha.equals(BakeriesReader.sha(descriptor))) return null;
            var code = view.readFile(type + ".class");
            return code != null && typeSha.equals(BakeriesReader.sha(code)) ? code : null;
        }
    }

    // TerraBlender owns IExtendedParameterList and provides the same shallow clone and covariant bridge.
    static final Source TERRA = new Source("terrablender",
            "0628c8c33b270282b09a650f4ed51382d461d95170c9f017c5812027e261ac72", "terrablender.mixins.json",
            "3007c21d906020c9589d14209fd0deb08c1cffc81b421156b7f7c38a5bc3b289",
            "terrablender/mixin/MixinParameterList",
            "598fa9e9e64d3676c0b4a860f63616ab69a765e2370adb24d0d3076b5a3f3a36");
    static final Source SPY = new Source("biomespy",
            "7c92792abf845fc544cca99f4e4e30c1c3c354a61c14cfe19af1d57a6265f255", "biomespy.mixins.json",
            "718eda23aba73507c1125ccd206a6da29185d9ef00b6aa9d2a00e380138bf1d5",
            "com/moepus/biomespy/mixin/compat/terrablender/ParameterListMixin",
            "b8ae1510535dcd1cffe9960683298fd82c5567c4a6ff82ded455a3a4dd8f5811");
    // Patchouli's required progress accessor also implements ClientAdvancementsManager.getProgress.
    static final Source PATCHOULI = new Source("patchouli",
            "00f9e611930614eacd565916c906a4341363e4a43e271c1a01bda8227707dd49", "patchouli_xplat.mixins.json",
            "081a5617cf848919dd1fe0eb07ba6e5f518a0ee153a089c9cc5199e60e0314ad",
            "vazkii/patchouli/mixin/client/AccessorClientAdvancements",
            "9e0ccb2b28f9d74213317901c5e2343df6f3a5ca264eb391b744f7c1677577d9");
    static final Source BAKERIES = new Source("bakeries",
            "e0fd4ea10c532908829e46d4553683ab9de5087d871d4b53fe44d12ad2df2c55", "bakeries.mixins.json",
            "9f5760e213ce852aeb33e5e16570cade24e9049975a3e2add7f13381de15cb68",
            "com/renyigesai/bakeries/common/mixin/ClientAdvancementsMixin",
            "7409ebc77df59d1c75c8f44380bbc3ecf569b73855bd685caaba25efbe6e5aa6");

    static final Set<String> CLONES = Set.of("clone()Ljava/lang/Object;",
                "clone()Lnet/minecraft/world/level/biome/Climate$ParameterList;");
    static final Set<String> PROGRESS = Set.of("getProgress()Ljava/util/Map;");

    @Override public void createProcessors(Context context, Collector collector) {
        var loader = FMLLoader.getCurrentOrNull();
        if (loader == null || !loader.isProduction() || loader.getLoadingModList() == null) return;
        var versions = loader.getVersionInfo();
        if (versions == null || !"26.1.2".equals(versions.mcVersion())
                || !"26.1.2.130".equals(versions.neoForgeVersion())) return;
        bind(loader, collector, SPY, TERRA, CLONES);
        if (loader.getDist().isClient()) {
            bind(loader, collector, BAKERIES, PATCHOULI, PROGRESS);
        }
    }

    private static void bind(FMLLoader loader, Collector collector, Source user, Source owner, Set<String> methods) {
        try {
            var original = user.verified(user.contents(loader));
            if (original != null && owner.verified(owner.contents(loader)) != null) {
                collector.add(new Binding(user, owner, methods, original));
            }
        } catch (IOException unavailable) {
            // Keep both original implementations if either input cannot be verified.
        }
    }

    record Binding(Source user, Source owner, Set<String> methods, byte[] original) implements ClassProcessor {
        @Override public ProcessorName name() { return new ProcessorName("reforging", "shared_" + user.id); }
        @Override public Set<ProcessorName> runsAfter() { return Set.of(ClassProcessorIds.ACCESS_TRANSFORMERS); }
        @Override public Set<ProcessorName> runsBefore() { return Set.of(ClassProcessorIds.MIXIN); }
        @Override public boolean handlesClass(SelectionContext context) {
            return !context.empty() && user.type.equals(context.type().getInternalName());
        }

        private static byte[] encode(ClassNode node) {
            var out = new ClassWriter(0);
            node.accept(out);
            return out.toByteArray();
        }

        @Override public ComputeFlags processClass(TransformationContext context) {
            var node = context.node();
            if (context.empty() || !user.type.equals(context.type().getInternalName()) || !user.type.equals(node.name)
                    || !user.typeSha.equals(HexFormat.of().formatHex(context.initialSha256()))) {
                return ComputeFlags.NO_REWRITE;
            }
            // Avoid dropping a method that another early processor has already changed.
            var expected = new ClassNode();
            new ClassReader(original).accept(expected, ClassReader.EXPAND_FRAMES);
            if (!Arrays.equals(encode(expected), encode(node))) return ComputeFlags.NO_REWRITE;
            var duplicates = node.methods.stream().filter(m -> methods.contains(m.name + m.desc)).toList();
            if (duplicates.size() != methods.size()) return ComputeFlags.NO_REWRITE;
            node.methods.removeAll(duplicates);
            context.audit("Use the existing public implementation from " + owner.id, methods.toArray(String[]::new));
            return ComputeFlags.SIMPLE_REWRITE;
        }
    }
}
