import java.lang.reflect.InvocationTargetException;
import java.nio.file.Path;
import java.util.*;
import java.util.zip.ZipFile;
import net.latrox.reforging.initsafety.SodiumPromptProvider;
import org.objectweb.asm.*;
import org.objectweb.asm.commons.*;
import org.objectweb.asm.tree.*;
import org.objectweb.asm.tree.analysis.*;

/** Native method instructions are executed with only GUI field types replaced by Object. */
public final class SodiumPromptTests {
    private static int checks;
    private static byte[] original;

    public static void main(String[] args) throws Exception {
        try (ZipFile jar = new ZipFile(Path.of(args[0]).toFile())) {
            original = jar.getInputStream(jar.getEntry(SodiumPromptProvider.TARGET + ".class")).readAllBytes();
        }
        ClassNode node = read();
        Map<String, byte[]> before = methods(node);
        Object broken = fixture(node).getConstructor().newInstance();
        try {
            broken.getClass().getMethod("getWidgets").invoke(broken);
            throw new AssertionError("Original pre-init call must reproduce the NPE");
        } catch (InvocationTargetException e) {
            check(e.getCause() instanceof NullPointerException, "native original reproduces observed NPE");
        }
        check(SodiumPromptProvider.rewrite(node), "native method transformed");
        check(!SodiumPromptProvider.rewrite(node), "second application is idempotent");
        Map<String, byte[]> after = methods(node);
        check(before.keySet().equals(after.keySet()), "all original methods retained");
        for (String name : before.keySet()) {
            if (!name.equals("getWidgets()Ljava/util/List;"))
                check(Arrays.equals(before.get(name), after.get(name)), "unrelated method unchanged: " + name);
        }
        new Analyzer<>(new BasicVerifier()).analyze(node.name, widgets(node));
        check(true, "ASM verifies native transformed method");
        Class<?> type = fixture(node);
        Object instance = type.getConstructor().newInstance();
        var action = type.getField("actionButton");
        var close = type.getField("closeButton");
        var get = type.getMethod("getWidgets");
        check(((List<?>) get.invoke(instance)).isEmpty(), "both buttons absent before init");
        Object first = new Object(), second = new Object();
        action.set(instance, first);
        check(((List<?>) get.invoke(instance)).isEmpty(), "partial initialization is not exposed");
        close.set(instance, second);
        List<?> ready = (List<?>) get.invoke(instance);
        check(ready.size() == 2 && ready.get(0) == first && ready.get(1) == second, "ready widget identity and order preserved");
        try { ready.clear(); throw new AssertionError("Widget list unexpectedly mutable"); }
        catch (UnsupportedOperationException expected) { check(true, "ready list remains immutable"); }
        action.set(instance, null);
        check(((List<?>) get.invoke(instance)).isEmpty(), "other partial state is safe");
        action.set(instance, first);
        check(((List<?>) get.invoke(instance)).size() == 2, "reinitialization exposes both widgets");
        reject(n -> n.name = "unrelated/ScreenPrompt", "wrong target");
        reject(n -> n.fields.removeIf(f -> f.name.equals("actionButton")), "missing button field");
        reject(n -> widgets(n).desc = "()Ljava/util/Collection;", "changed return type");
        reject(n -> n.methods.add(widgets(n)), "ambiguous method");
        reject(n -> widgets(n).instructions.insert(new InsnNode(Opcodes.NOP)), "changed list body");
        reject(n -> n.methods.removeIf(m -> m.name.equals("init")), "missing init lifecycle");
        ClassNode drift = read();
        SodiumPromptProvider.rewrite(drift);
        for (AbstractInsnNode i : widgets(drift).instructions) {
            if (i instanceof JumpInsnNode jump) { jump.setOpcode(Opcodes.IFNONNULL); break; }
        }
        try { SodiumPromptProvider.rewrite(drift); throw new AssertionError("Accepted changed guard"); }
        catch (IllegalStateException expected) { check(true, "changed existing guard rejected"); }
        System.out.println("SODIUM_PROMPT_TESTS_OK checks=" + checks);
    }

    private static void reject(java.util.function.Consumer<ClassNode> mutation, String label) {
        ClassNode node = read(); mutation.accept(node);
        try { SodiumPromptProvider.rewrite(node); throw new AssertionError("Accepted " + label); }
        catch (IllegalStateException expected) { check(true, label + " rejected"); }
    }
    private static ClassNode read() {
        ClassNode node = new ClassNode(); new ClassReader(original).accept(node, 0); return node;
    }
    private static MethodNode widgets(ClassNode node) {
        return node.methods.stream().filter(m -> m.name.equals("getWidgets")).findFirst().orElseThrow();
    }
    private static Map<String, byte[]> methods(ClassNode node) {
        Map<String, byte[]> result = new LinkedHashMap<>();
        for (MethodNode method : node.methods) {
            ClassWriter writer = new ClassWriter(0);
            writer.visit(Opcodes.V25, Opcodes.ACC_PUBLIC, "MethodSnapshot", null, "java/lang/Object", null);
            method.accept(writer); writer.visitEnd(); result.put(method.name + method.desc, writer.toByteArray());
        }
        return result;
    }
    private static Class<?> fixture(ClassNode source) {
        String name = "PromptFixture";
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        writer.visit(Opcodes.V25, Opcodes.ACC_PUBLIC, name, null, "java/lang/Object", null);
        for (String field : List.of("actionButton", "closeButton"))
            writer.visitField(Opcodes.ACC_PUBLIC, field, "Ljava/lang/Object;", null, null).visitEnd();
        MethodVisitor init = writer.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode(); init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitInsn(Opcodes.RETURN); init.visitMaxs(0, 0); init.visitEnd();
        Remapper remap = new Remapper(Opcodes.ASM9) {
            @Override public String map(String internalName) {
                if (internalName.equals(source.name)) return name;
                if (internalName.equals("net/caffeinemc/mods/sodium/client/gui/widgets/FlatButtonWidget")) return "java/lang/Object";
                return internalName;
            }
        };
        widgets(source).accept(new ClassRemapper(writer, remap));
        writer.visitEnd();
        byte[] bytes = writer.toByteArray();
        return new ClassLoader(SodiumPromptTests.class.getClassLoader()) {
            Class<?> loadFixture() { return defineClass(null, bytes, 0, bytes.length); }
        }.loadFixture();
    }
    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
        checks++;
    }
}
