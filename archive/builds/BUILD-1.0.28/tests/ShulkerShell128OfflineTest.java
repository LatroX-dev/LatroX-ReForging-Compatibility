import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.jar.Manifest;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import net.latrox.reforging.supplementaries.ShulkerShellCompatProvider;
import net.neoforged.neoforgespi.transformation.ClassProcessor;
import net.neoforged.neoforgespi.transformation.ClassProcessorIds;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.BasicVerifier;

public final class ShulkerShell128OfflineTest {
    private static final String TARGET = ShulkerShellCompatProvider.Processor.TARGET;
    private static final String SERVICE_FILE = "META-INF/services/net.neoforged.neoforgespi.transformation.ClassProcessorProvider";

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    private static byte[] readZipEntry(File jarFile, String entryName) throws Exception {
        try (ZipFile zip = new ZipFile(jarFile)) {
            ZipEntry entry = zip.getEntry(entryName);
            require(entry != null, "Missing ZIP entry " + entryName + " in " + jarFile);
            try (InputStream in = zip.getInputStream(entry)) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                in.transferTo(out);
                return out.toByteArray();
            }
        }
    }

    private static List<AbstractInsnNode> nonFrameInsns(MethodNode method) {
        List<AbstractInsnNode> list = new ArrayList<>();
        for (AbstractInsnNode insn = method.instructions.getFirst(); insn != null; insn = insn.getNext()) {
            if (insn.getOpcode() >= 0) {
                list.add(insn);
            }
        }
        return list;
    }

    public static void main(String[] args) throws Exception {
        require(args.length == 2, "Usage: ShulkerShell128OfflineTest <supplementaries.jar> <companion-1.0.28.jar>");
        File suppJar = new File(args[0]);
        File companionJar = new File(args[1]);

        byte[] origBytes = readZipEntry(suppJar, TARGET + ".class");
        ClassNode node = new ClassNode();
        new ClassReader(origBytes).accept(node, 0);

        ShulkerShellCompatProvider.Processor proc = new ShulkerShellCompatProvider.Processor();
        require("reforging:supplementaries_shulker_shell_compat".equals(proc.name().toString()), "Unexpected ProcessorName");
        require(Set.of(ClassProcessorIds.MIXIN).equals(proc.runsBefore()), "Unexpected runsBefore");
        require(proc.handlesClass(new ClassProcessor.SelectionContext(Type.getObjectType(TARGET), false)),
                "Processor must handle ShulkerShellItem");
        require(!proc.handlesClass(new ClassProcessor.SelectionContext(Type.getObjectType("net/minecraft/world/item/Items"), false)),
                "Processor must ignore unrelated classes");

        ShulkerShellCompatProvider.Processor.rewrite(node);
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        node.accept(cw);
        byte[] rewritten = cw.toByteArray();

        ClassNode parsed = new ClassNode();
        new ClassReader(rewritten).accept(parsed, 0);

        MethodNode ctor = null;
        for (MethodNode m : parsed.methods) {
            new Analyzer<>(new BasicVerifier()).analyze(parsed.name, m);
            if ("<init>".equals(m.name) && "(Lnet/minecraft/world/item/Item$Properties;)V".equals(m.desc)) {
                ctor = m;
            }
            for (AbstractInsnNode insn = m.instructions.getFirst(); insn != null; insn = insn.getNext()) {
                if (insn instanceof FieldInsnNode f) {
                    require(!"EQUIPPABLE".equals(f.name), "DataComponents.EQUIPPABLE must not remain in " + m.name);
                }
                if (insn instanceof MethodInsnNode c && "<init>".equals(m.name)) {
                    require(!"createAttributes".equals(c.name) && !"component".equals(c.name) && !"attributes".equals(c.name),
                            "Helmet attribute/component call remained in ctor: " + c.name);
                }
            }
        }
        require(ctor != null, "Missing rewritten ctor");
        List<AbstractInsnNode> insns = nonFrameInsns(ctor);
        require(insns.size() == 4, "Expected exactly 4 ctor instructions, got " + insns.size());
        require(insns.get(0).getOpcode() == Opcodes.ALOAD && ((VarInsnNode) insns.get(0)).var == 0, "Expected ALOAD 0");
        require(insns.get(1).getOpcode() == Opcodes.ALOAD && ((VarInsnNode) insns.get(1)).var == 1, "Expected ALOAD 1");
        require(insns.get(2).getOpcode() == Opcodes.INVOKESPECIAL, "Expected INVOKESPECIAL Item.<init>");
        require(insns.get(3).getOpcode() == Opcodes.RETURN, "Expected RETURN");
        System.out.println("[PASS] Supplementaries ShulkerShellItem rewrite & BasicVerifier check (" + rewritten.length + " bytes)");

        // Negative fail-closed test: missing DataComponents.EQUIPPABLE must reject
        ClassNode badNode = new ClassNode();
        badNode.name = TARGET;
        badNode.superName = "net/minecraft/world/item/Item";
        MethodNode badCtor = new MethodNode(Opcodes.ACC_PUBLIC, "<init>", "(Lnet/minecraft/world/item/Item$Properties;)V", null, null);
        badCtor.instructions.add(new VarInsnNode(Opcodes.ALOAD, 0));
        badCtor.instructions.add(new VarInsnNode(Opcodes.ALOAD, 1));
        badCtor.instructions.add(new MethodInsnNode(Opcodes.INVOKESPECIAL, "net/minecraft/world/item/Item", "<init>", "(Lnet/minecraft/world/item/Item$Properties;)V", false));
        badCtor.instructions.add(new InsnNode(Opcodes.RETURN));
        badNode.methods.add(badCtor);
        boolean rejected = false;
        try {
            ShulkerShellCompatProvider.Processor.rewrite(badNode);
        } catch (IllegalStateException expected) {
            rejected = expected.getMessage().contains("ShulkerShellItem constructor contract");
        }
        require(rejected, "Negative fail-closed check failed");
        System.out.println("[PASS] Negative fail-closed guard on missing EQUIPPABLE");

        // Verify built 1.0.28 JAR services & manifest
        String serviceText = new String(readZipEntry(companionJar, SERVICE_FILE), StandardCharsets.UTF_8);
        List<String> providers = serviceText.lines().map(String::trim).filter(s -> !s.isEmpty() && !s.startsWith("#")).toList();
        require(providers.size() == 49, "Expected 49 early providers, got " + providers.size());
        require(providers.contains("net.latrox.reforging.supplementaries.ShulkerShellCompatProvider"),
                "Missing ShulkerShellCompatProvider in service descriptor");
        Manifest mf = new Manifest(new java.io.ByteArrayInputStream(readZipEntry(companionJar, "META-INF/MANIFEST.MF")));
        require("1.0.28".equals(mf.getMainAttributes().getValue("Implementation-Version")), "Manifest version mismatch");
        System.out.println("[PASS] Built Companion 1.0.28 JAR has 49 ClassProcessorProviders and version 1.0.28");
        System.out.println("ALL COMPANION 1.0.28 OFFLINE TESTS PASSED!");
    }
}
