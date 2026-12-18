package net.latrox.reforging.bakeries.loader;

import java.io.IOException;
import java.nio.file.DirectoryIteratorException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.WeakHashMap;
import net.neoforged.fml.jarcontents.CompositeJarContents;
import net.neoforged.fml.jarcontents.FolderJarContents;
import net.neoforged.fml.jarcontents.JarContents;
import net.neoforged.fml.jarcontents.JarFileContents;
import net.neoforged.neoforgespi.transformation.ClassProcessor;
import net.neoforged.neoforgespi.transformation.ClassProcessorIds;
import net.neoforged.neoforgespi.transformation.ClassProcessorProvider;
import net.neoforged.neoforgespi.transformation.ProcessorName;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.VarInsnNode;

/**
 * Keep the original file-pack supplier for our descriptor-only overlays.
 * FML and Mixin continue to read the composite. Only NeoForge's pack factory
 * sees the original JAR, retaining its native overlays, validation and ZIP index.
 */
public final class DescriptorPackProvider implements ClassProcessorProvider {
    static final String TARGET = "net/neoforged/neoforge/resource/ResourcePackLoader";
    static final String SHA256 = "144d0b96521cc5e90bceee4f0996c3b862cd7985b677f45800dcecbfc7bf23ed";
    private static final String CONTENTS = "Lnet/neoforged/fml/jarcontents/JarContents;";
    private static final String FACTORY = "(" + CONTENTS + ")Lnet/minecraft/server/packs/repository/Pack$ResourcesSupplier;";
    private static final String OWNER = "net/latrox/reforging/bakeries/loader/DescriptorPackProvider";

    // Final CompositeJarContents uses Object identity. Values do not reference the key.
    private static final Map<CompositeJarContents, Overlay> VIEWS =
            Collections.synchronizedMap(new WeakHashMap<>());

    /** Called only by NativeMixinDescriptors after it verifies the source and writes all reviewed JSONs. */
    static void register(JarContents contents, JarContents source, Path directory, Map<String, byte[]> adapted) {
        if (!(contents instanceof CompositeJarContents view) || !(source instanceof JarFileContents jar)) return;
        var files = new HashMap<String, byte[]>();
        for (var entry : adapted.entrySet()) {
            if (!entry.getKey().matches("[A-Za-z0-9._+-]+[.]json")) return;
            files.put(entry.getKey(), entry.getValue().clone());
        }
        try {
            var temp = Path.of(System.getProperty("java.io.tmpdir")).toAbsolutePath().normalize();
            if (!directory.toAbsolutePath().normalize().getParent().equals(temp)
                    || !directory.getFileName().toString().startsWith("reforging-mixins-")) return;
            var path = jar.getPrimaryPath();
            if (path.getFileSystem() != temp.getFileSystem()) return;
            var entry = new Overlay(jar, path, attributes(path), directory, attributes(directory), Map.copyOf(files));
            if (entry.matches(view)) VIEWS.put(view, entry);
        } catch (IOException | DirectoryIteratorException ignored) {
            // An unverified filesystem view must retain normal NeoForge behavior.
        }
    }

    private static BasicFileAttributes attributes(Path path) throws IOException {
        return Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
    }

    private record Overlay(JarFileContents source, Path archive, BasicFileAttributes original,
                           Path directory, BasicFileAttributes folder, Map<String, byte[]> files) {
        boolean matches(CompositeJarContents view) throws IOException {
            var delegates = view.getDelegates(); // FML returns delegates in lookup order.
            if (!view.isFiltered() || delegates.size() != 2 || delegates.get(1) != source
                    || !(delegates.getFirst() instanceof FolderJarContents overlay)
                    || !directory.equals(overlay.getPrimaryPath()) || !archive.equals(view.getPrimaryPath())) return false;
            var current = attributes(archive);
            var dir = attributes(directory);
            if (!original.isRegularFile() || !current.isRegularFile() || !folder.isDirectory() || !dir.isDirectory()
                    || !Objects.equals(original.fileKey(), current.fileKey()) || original.size() != current.size()
                    || !original.lastModifiedTime().equals(current.lastModifiedTime())
                    || !Objects.equals(folder.fileKey(), dir.fileKey())) return false;
            int found = 0;
            try (var paths = Files.newDirectoryStream(directory)) {
                for (var file : paths) {
                    var name = file.getFileName().toString();
                    byte[] expected = files.get(name);
                    if (expected == null) return false;
                    var attrs = attributes(file);
                    if (!attrs.isRegularFile() || attrs.size() != expected.length
                            || !Arrays.equals(expected, Files.readAllBytes(file))
                            || !Arrays.equals(expected, view.readFile(name))) return false;
                    found++;
                }
            }
            return found == files.size();
        }
    }

    public static JarContents forPack(JarContents contents) {
        if (!(contents instanceof CompositeJarContents view)) return contents;
        var entry = VIEWS.get(view);
        if (entry == null) return contents;
        try {
            if (entry.matches(view)) return entry.source();
        } catch (IOException | DirectoryIteratorException ignored) {
            // If anything changed, let the original factory inspect the entire view.
        }
        return contents;
    }

    @Override public void createProcessors(Context context, Collector collector) {
        collector.add(new Processor());
    }

    public static final class Processor implements ClassProcessor {
        @Override public ProcessorName name() { return new ProcessorName("reforging", "descriptor_resource_pack"); }
        @Override public Set<ProcessorName> runsBefore() { return Set.of(ClassProcessorIds.MIXIN); }
        @Override public boolean handlesClass(SelectionContext context) {
            return !context.empty() && TARGET.equals(context.type().getInternalName());
        }
        @Override public ComputeFlags processClass(TransformationContext context) {
            if (!SHA256.equals(HexFormat.of().formatHex(context.initialSha256()))) return ComputeFlags.NO_REWRITE;
            rewrite(context.node());
            context.audit("Restore native file packs for verified descriptor-only views");
            return ComputeFlags.SIMPLE_REWRITE;
        }
    }

    static void rewrite(ClassNode node) {
        if (!TARGET.equals(node.name)) throw new IllegalArgumentException(node.name);
        var matches = node.methods.stream().filter(m -> m.name.equals("createPackForJarContents")
                && m.desc.equals(FACTORY) && (m.access & Opcodes.ACC_STATIC) != 0).toList();
        if (matches.size() != 1) throw new IllegalStateException("Unexpected NeoForge pack factory");
        var method = matches.getFirst();
        for (var ins : method.instructions) {
            if (ins instanceof MethodInsnNode call && OWNER.equals(call.owner))
                throw new IllegalStateException("Descriptor pack hook already installed");
        }
        // Identical parameter type and no new branch, locals or stack maximum.
        var code = new InsnList();
        code.add(new VarInsnNode(Opcodes.ALOAD, 0));
        code.add(new MethodInsnNode(Opcodes.INVOKESTATIC, OWNER, "forPack", "(" + CONTENTS + ")" + CONTENTS, false));
        code.add(new VarInsnNode(Opcodes.ASTORE, 0));
        method.instructions.insert(code);
    }
}
