package net.latrox.reforging.bakeries.loader;

import java.io.IOException;
import java.nio.file.Files;
import java.util.HexFormat;
import java.util.Map;
import java.util.Set;
import net.neoforged.fml.jarcontents.JarContents;
import net.neoforged.fml.loading.FMLLoader;
import net.neoforged.neoforgespi.transformation.ClassProcessor;
import net.neoforged.neoforgespi.transformation.ClassProcessorIds;
import net.neoforged.neoforgespi.transformation.ClassProcessorProvider;
import net.neoforged.neoforgespi.transformation.ProcessorName;
import org.objectweb.asm.Opcodes;

/** Mirror KubeJS's two tag access transformers on the corresponding ModernFix cache overwrites. */
public final class TagCacheBindingProvider implements ClassProcessorProvider {
    private static final String MODERNFIX = "d6e9c95e173089029c54d4985d4bd89c11260b60707a1e5cff92ec22eb078329";
    private static final String KUBEJS = "f208362cb1057c9ab994685dcb103f92cc320c83f96425e19cb96a097d85e959";
    private static final String ACCESS_RULES = "78af2c0fab12c37523790c594949f20e5c5f217ad68c8bb4f97150abeb3376a0";
    private static final String PREFIX = "org/embeddedt/modernfix/common/mixin/perf/tag_id_caching/";
    private record Rule(String method, String descriptor, String digest) {}
    private static final Map<String, Rule> RULES = Map.of(
            PREFIX + "TagEntryMixin", new Rule("elementOrTag",
                    "()Lnet/minecraft/util/ExtraCodecs$TagOrElementLocation;",
                    "9f4497f2dcace330ef2585a9d9dcc5320ba019ba49ca34c36ffa8f07c2b59c5f"),
            PREFIX + "TagOrElementLocationMixin", new Rule("decoratedId", "()Ljava/lang/String;",
                    "f4a3a75fb010a02740fe20dd16d33b6b428cc0eff15a2d75084113ec38083c68"));

    @Override public void createProcessors(Context context, Collector collector) {
        var loader = FMLLoader.getCurrentOrNull();
        if (loader == null || !loader.isProduction() || loader.getLoadingModList() == null) return;
        var versions = loader.getVersionInfo();
        if (versions == null || !"26.1.2".equals(versions.mcVersion())
                || !"26.1.2.130".equals(versions.neoForgeVersion())) return;
        var modernfix = loader.getLoadingModList().getModFileById("modernfix");
        var kubejs = loader.getLoadingModList().getModFileById("kubejs");
        if (modernfix != null && kubejs != null
                && compatible(modernfix.getFile().getContents(), kubejs.getFile().getContents())) {
            collector.add(new Processor());
        }
    }

    static boolean compatible(JarContents modernfix, JarContents kubejs) {
        try {
            if (!pinned(modernfix, MODERNFIX) || !pinned(kubejs, KUBEJS)) return false;
            byte[] rules = kubejs.readFile("META-INF/accesstransformer.cfg");
            return rules != null && ACCESS_RULES.equals(BakeriesReader.sha(rules));
        } catch (IOException unavailable) {
            return false;
        }
    }

    // A verified descriptor overlay may also contribute a directory, but never a second JAR.
    private static boolean pinned(JarContents view, String sha) throws IOException {
        var jars = view.getContentRoots().stream().filter(Files::isRegularFile).toList();
        return jars.size() == 1 && NativeMixinDescriptors.matches(jars.getFirst(), sha);
    }

    public static final class Processor implements ClassProcessor {
        @Override public ProcessorName name() { return new ProcessorName("reforging", "tag_cache_bindings"); }
        @Override public Set<ProcessorName> runsAfter() { return Set.of(ClassProcessorIds.ACCESS_TRANSFORMERS); }
        @Override public Set<ProcessorName> runsBefore() { return Set.of(ClassProcessorIds.MIXIN); }
        @Override public boolean handlesClass(SelectionContext context) {
            return !context.empty() && RULES.containsKey(context.type().getInternalName());
        }

        @Override public ComputeFlags processClass(TransformationContext context) {
            var node = context.node();
            var rule = RULES.get(context.type().getInternalName());
            if (context.empty() || rule == null || !context.type().getInternalName().equals(node.name)
                    || !rule.digest().equals(HexFormat.of().formatHex(context.initialSha256()))) {
                return ComputeFlags.NO_REWRITE;
            }
            var methods = node.methods.stream().filter(m ->
                    rule.method().equals(m.name) && rule.descriptor().equals(m.desc)).toList();
            if (methods.size() != 1) return ComputeFlags.NO_REWRITE;
            var method = methods.getFirst();
            if (method.access != Opcodes.ACC_PRIVATE || method.visibleAnnotations == null
                    || method.visibleAnnotations.stream().noneMatch(a ->
                            "Lorg/spongepowered/asm/mixin/Overwrite;".equals(a.desc))) return ComputeFlags.NO_REWRITE;
            method.access = Opcodes.ACC_PUBLIC;
            context.audit("Align ModernFix tag cache overwrite with KubeJS access rules", method.name);
            return ComputeFlags.SIMPLE_REWRITE;
        }
    }
}
