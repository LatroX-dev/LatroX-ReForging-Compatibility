import java.io.*;
import java.lang.reflect.Method;
import java.lang.reflect.InvocationTargetException;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.zip.*;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import org.objectweb.asm.tree.analysis.*;
import net.neoforged.neoforgespi.transformation.ClassProcessor;
import net.latrox.reforging.emiprofiler.EmiProfilerProvider;
import net.minecraft.util.profiling.*;
import com.google.gson.GsonBuilder;

/** Real original class transformation plus native profiler execution, without a game. */
public final class EmiProfilerTest implements Opcodes {
    static int checks, sequence;
    static List<String> evidence = new ArrayList<>();
    static void check(boolean condition, String label) {
        if (!condition) throw new AssertionError(label);
        checks++; evidence.add(label);
    }
    interface Checked { void run() throws Exception; }
    static void rejects(Checked action, String label) throws Exception {
        try { action.run(); } catch (IllegalStateException expected) { check(true, label); return; }
        throw new AssertionError("Accepted " + label);
    }
    static ClassNode node(byte[] raw) { ClassNode n = new ClassNode(); new ClassReader(raw).accept(n, 0); return n; }
    static MethodNode method(ClassNode n) { return n.methods.stream().filter(m -> m.name.equals(EmiProfilerProvider.METHOD) && m.desc.equals(EmiProfilerProvider.DESC)).findFirst().orElseThrow(); }
    static byte[] bytes(ClassNode n) { var w = new ClassWriter(ClassWriter.COMPUTE_MAXS); n.accept(w); return w.toByteArray(); }
    static void apply(ClassNode n, byte[] hash) {
        new EmiProfilerProvider.Processor().processClass(new ClassProcessor.TransformationContext(
            Type.getObjectType(n.name), n, false, (message, args) -> {}, () -> hash));
    }
    static MethodInsnNode firstCall(ClassNode n) {
        for (var ins : method(n).instructions) if (ins instanceof MethodInsnNode call && call.owner.equals(EmiProfilerProvider.PROFILER)) return call;
        throw new AssertionError("Missing profiler call");
    }
    static List<MethodInsnNode> calls(ClassNode n) {
        List<MethodInsnNode> result = new ArrayList<>();
        for (var ins : method(n).instructions) if (ins instanceof MethodInsnNode call && call.owner.equals(EmiProfilerProvider.PROFILER)) result.add(call);
        return result;
    }
    static Method probe(ClassNode source) throws Exception {
        // Execute the exact original/transformed start and both finally calls with
        // a bounded throwing body. Rendering is deliberately outside this unit scope.
        var nativeCalls = calls(source);
        check(nativeCalls.size() == 3, "Three source profiler operations for probe");
        String name = "NativeTooltipScopeProbe" + (++sequence);
        var n = new ClassNode(); n.visit(V25, ACC_PUBLIC, name, null, "java/lang/Object", null);
        var m = new MethodNode(ACC_PUBLIC | ACC_STATIC, "run", "(Z)V", null, null);
        var start = new LabelNode(); var end = new LabelNode(); var handler = new LabelNode(); var success = new LabelNode();
        m.instructions.add(new LdcInsnNode("hover"));
        m.instructions.add(nativeCalls.get(0).clone(Map.of()));
        m.instructions.add(start);
        m.instructions.add(new VarInsnNode(ILOAD, 0)); m.instructions.add(new JumpInsnNode(IFEQ, success));
        m.instructions.add(new TypeInsnNode(NEW, "java/lang/IllegalArgumentException")); m.instructions.add(new InsnNode(DUP));
        m.instructions.add(new MethodInsnNode(INVOKESPECIAL, "java/lang/IllegalArgumentException", "<init>", "()V", false)); m.instructions.add(new InsnNode(ATHROW));
        m.instructions.add(success); m.instructions.add(end);
        m.instructions.add(nativeCalls.get(1).clone(Map.of())); m.instructions.add(new InsnNode(RETURN));
        m.instructions.add(handler); m.instructions.add(new VarInsnNode(ASTORE, 1));
        m.instructions.add(nativeCalls.get(2).clone(Map.of())); m.instructions.add(new VarInsnNode(ALOAD, 1)); m.instructions.add(new InsnNode(ATHROW));
        m.tryCatchBlocks.add(new TryCatchBlockNode(start, end, handler, null)); n.methods.add(m);
        var writer = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS); n.accept(writer);
        byte[] data = writer.toByteArray();
        return new ClassLoader(EmiProfilerTest.class.getClassLoader()) {
            Class<?> define() { return defineClass(name, data, 0, data.length); }
        }.define().getMethod("run", boolean.class);
    }
    static void nativeFrame(Method probe, boolean throwing, boolean patched) throws Exception {
        var a = new ActiveProfiler(System::nanoTime, () -> 1, () -> true);
        var b = new ActiveProfiler(System::nanoTime, () -> 1, () -> true);
        try (var scope = Profiler.use(ProfilerFiller.combine(a, b))) {
            var p = Profiler.get();
            p.push("frame"); p.push("extract"); p.push("gui"); p.push("screen");
            try { probe.invoke(null, throwing); check(!throwing, "Normal native tooltip branch"); }
            catch (InvocationTargetException ex) { check(throwing && ex.getCause() instanceof IllegalArgumentException, "Throwing native tooltip branch preserved"); }
            p.pop(); p.pop(); p.popPush("gpuAsync"); p.pop(); p.push("render"); p.pop(); p.pop();
        }
        String root = "root\u001eframe", hover = root + "\u001eextract\u001egui\u001escreen\u001ehover";
        for (var profiler : List.of(a, b)) {
            check((profiler.getEntry(hover) != null) == patched, "Native hover retains caller hierarchy: " + patched + "/" + throwing);
            check((profiler.getEntry(root + "\u001erender") != null) == patched, "Native render remains in frame: " + patched + "/" + throwing);
            check((profiler.getEntry("root\u001erender") != null) != patched, "Native old parent corruption reproduced only before fix: " + patched + "/" + throwing);
        }
    }
    public static void main(String[] args) throws Exception {
        byte[] raw;
        try (var z = new ZipFile(args[0])) { raw = z.getInputStream(z.getEntry(EmiProfilerProvider.TARGET + ".class")).readAllBytes(); }
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(raw);
        check(HexFormat.of().formatHex(digest).equals(EmiProfilerProvider.HASH), "Reviewed original class SHA-256");
        ClassNode original = node(raw), patched = node(raw);
        apply(patched, digest);
        check(firstCall(original).name.equals("swap") && firstCall(patched).name.equals("push"), "Only hover scope starts with push");
        byte[] emitted = bytes(patched); Files.write(Path.of(args[1]), emitted);
        var emittedNode = node(emitted);
        new Analyzer<>(new BasicVerifier()).analyze(emittedNode.name, method(emittedNode));
        check(true, "Entire emitted tooltip method JVM instruction/stack analysis");
        firstCall(patched).name = "swap";
        check(Arrays.equals(bytes(original), bytes(patched)), "Undoing one call name restores entire original class byte-for-byte");
        apply(patched, digest);
        byte[] wrong = digest.clone(); wrong[0] ^= 1;
        rejects(() -> apply(node(raw), wrong), "Unknown original hash rejected");
        rejects(() -> apply(patched, digest), "Double application rejected");
        var renamed = node(raw); renamed.name += "Other";
        rejects(() -> apply(renamed, digest), "Unrelated class rejected");
        var missing = node(raw); missing.methods.remove(method(missing));
        rejects(() -> apply(missing, digest), "Missing target method rejected");
        var access = node(raw); method(access).access &= ~ACC_STATIC;
        rejects(() -> apply(access, digest), "Changed method access rejected");
        var descriptor = node(raw); method(descriptor).desc = "()V";
        rejects(() -> apply(descriptor, digest), "Changed method descriptor rejected");
        var literal = node(raw); ((LdcInsnNode) firstCall(literal).getPrevious()).cst = "different";
        rejects(() -> apply(literal, digest), "Changed hover literal rejected");
        var invocation = node(raw); firstCall(invocation).setOpcode(INVOKEVIRTUAL);
        rejects(() -> apply(invocation, digest), "Changed invocation kind rejected");
        var extra = node(raw); method(extra).instructions.insert(new MethodInsnNode(INVOKESTATIC, EmiProfilerProvider.PROFILER, "pop", "()V", false));
        rejects(() -> apply(extra, digest), "Additional scope operation rejected");
        var noFinally = node(raw); var last = calls(noFinally).getLast(); method(noFinally).instructions.remove(last);
        rejects(() -> apply(noFinally, digest), "Missing finally pop rejected");
        Method before = probe(original), after = probe(patched);
        for (boolean throwing : List.of(false, true)) { nativeFrame(before, throwing, false); nativeFrame(after, throwing, true); }
        var result = new LinkedHashMap<String, Object>(); result.put("status", "PASS"); result.put("checks", checks);
        result.put("evidence", evidence); result.put("originalClassSha256", HexFormat.of().formatHex(digest));
        result.put("emittedClassSha256", HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(emitted)));
        result.put("nativeProfiler", "Original Minecraft ActiveProfiler/Profiler and original SEMI EmiProfiler; normal and throwing finally paths, dual collectors");
        Files.writeString(Path.of(args[2]), new GsonBuilder().setPrettyPrinting().create().toJson(result));
        System.out.println("PASS " + checks + " targeted tooltip profiler checks");
    }
}
