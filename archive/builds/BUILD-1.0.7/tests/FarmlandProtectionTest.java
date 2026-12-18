import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.function.Consumer;
import java.util.zip.*;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import org.objectweb.asm.tree.analysis.*;
import net.neoforged.neoforgespi.transformation.ClassProcessor;
import net.latrox.reforging.farmland.FarmlandProtectionProvider;
import com.google.gson.GsonBuilder;

/** Tests actual original-class transformation, not a synthetic upstream class. */
public final class FarmlandProtectionTest implements Opcodes {
    static int checks;
    static final List<String> evidence = new ArrayList<>();
    static void check(boolean condition, String label) {
        if (!condition) throw new AssertionError(label);
        checks++; evidence.add(label);
    }
    static byte[] read(String jar, String name) throws Exception {
        try (var z = new ZipFile(jar)) { return z.getInputStream(z.getEntry(name + ".class")).readAllBytes(); }
    }
    static String sha(byte[] raw) throws Exception { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(raw)); }
    static ClassNode node(byte[] raw) { var n = new ClassNode(); new ClassReader(raw).accept(n, 0); return n; }
    static byte[] bytes(ClassNode n) { var w = new ClassWriter(ClassWriter.COMPUTE_MAXS); n.accept(w); return w.toByteArray(); }
    static MethodNode method(ClassNode n) { return n.methods.stream().filter(m -> m.name.equals("fallOn") && m.desc.equals(FarmlandProtectionProvider.FALL)).findFirst().orElseThrow(); }
    static MethodInsnNode call(ClassNode n, String name) {
        for (var i : method(n).instructions) if (i instanceof MethodInsnNode c && c.name.equals(name)) return c;
        throw new AssertionError("Missing call " + name);
    }
    static void apply(ClassNode n, byte[] digest, List<String> audit) {
        var flags = new FarmlandProtectionProvider.Processor().processClass(new ClassProcessor.TransformationContext(
            Type.getObjectType(n.name), n, false, (message, args) -> audit.add(message), () -> digest));
        check(flags == ClassProcessor.ComputeFlags.COMPUTE_MAXS, "Transformer requests max-stack recomputation");
    }
    static void rejects(byte[] raw, byte[] digest, Consumer<ClassNode> mutate, String label) {
        ClassNode n = node(raw); mutate.accept(n); byte[] before = bytes(n); var audit = new ArrayList<String>();
        try { apply(n, digest, audit); }
        catch (IllegalStateException expected) {
            check(Arrays.equals(before, bytes(n)) && audit.isEmpty(), label + "; no mutation or success audit"); return;
        }
        throw new AssertionError("Accepted " + label);
    }
    static List<AbstractInsnNode> real(MethodNode m) {
        var result = new ArrayList<AbstractInsnNode>();
        for (var i : m.instructions) if (i.getOpcode() >= 0) result.add(i);
        return result;
    }
    static void nativeParentEvidence(String minecraft, String neoforge) throws Exception {
        byte[] parentRaw = read(minecraft, FarmlandProtectionProvider.PARENT);
        ClassNode parent = node(parentRaw); MethodNode fall = method(parent);
        var ins = real(fall);
        MethodInsnNode hook = null, damage = null, convert = null;
        for (var i : ins) if (i instanceof MethodInsnNode c) {
            if (c.owner.equals("net/neoforged/neoforge/common/CommonHooks") && c.name.equals("onFarmlandTrample")) hook = c;
            if (c.owner.equals("net/minecraft/world/level/block/Block") && c.name.equals("fallOn")) damage = c;
            if (c.name.equals("turnToDirt")) convert = c;
        }
        check(hook != null && convert != null && damage != null, "Installed native parent exposes trample hook, conversion and Block fall handling");
        check(ins.indexOf(hook) < ins.indexOf(convert) && ins.indexOf(convert) < ins.indexOf(damage), "Native event precedes conversion and fall damage");
        var branch = (JumpInsnNode) ins.get(ins.indexOf(hook) + 1);
        check(branch.getOpcode() == IFEQ, "Native rejected trample skips conversion");
        var next = branch.label.getNext(); while (next != null && next.getOpcode() < 0) next = next.getNext();
        check(next != null && ins.indexOf(next) > ins.indexOf(convert) && ins.indexOf(next) < ins.indexOf(damage), "Cancellation lands on unconditional original Block.fallOn argument loads");
        var tail = ins.subList(ins.indexOf(next), ins.size());
        check(tail.size() == 8 && tail.get(6) == damage && tail.get(7).getOpcode() == RETURN, "Native post-event tail contains only fall-damage delegation and return");
        for (int i = 0; i <= 5; i++) check(tail.get(i) instanceof VarInsnNode v && v.var == i && v.getOpcode() == (i == 5 ? DLOAD : ALOAD), "Native fall damage retains argument slot " + i);
        var common = node(read(neoforge, "net/neoforged/neoforge/common/CommonHooks"));
        var trample = common.methods.stream().filter(m -> m.name.equals("onFarmlandTrample")).findFirst().orElseThrow();
        boolean event = false, post = false, canceled = false;
        for (var i : trample.instructions) {
            if (i instanceof TypeInsnNode t && t.desc.endsWith("BlockEvent$FarmlandTrampleEvent")) event = true;
            if (i instanceof MethodInsnNode c && c.name.equals("post")) post = true;
            if (i instanceof MethodInsnNode c && c.name.equals("isCanceled")) canceled = true;
        }
        check(event && post && canceled, "Original NeoForge CommonHooks posts and checks FarmlandTrampleEvent cancellation");
        evidence.add("Native parent SHA-256: " + sha(parentRaw));
    }
    public static void main(String[] args) throws Exception {
        byte[] raw = read(args[0], FarmlandProtectionProvider.TARGET);
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(raw);
        check(sha(raw).equals(FarmlandProtectionProvider.HASH), "Installed original RU class SHA-256 matches reviewed input");
        var processor = new FarmlandProtectionProvider.Processor();
        check(processor.handlesClass(new ClassProcessor.SelectionContext(Type.getObjectType(FarmlandProtectionProvider.TARGET), false)), "Exact class selected without client-only gate");
        check(!processor.handlesClass(new ClassProcessor.SelectionContext(Type.getObjectType(FarmlandProtectionProvider.TARGET), true)), "Empty class rejected during selection");
        check(!processor.handlesClass(new ClassProcessor.SelectionContext(Type.getObjectType("unrelated/Block"), false)), "Unrelated class rejected during selection");
        ClassNode original = node(raw), patched = node(raw); var audit = new ArrayList<String>(); apply(patched, digest, audit);
        check(audit.size() == 1, "Exactly one success audit after rewrite");
        var m = method(patched); var instructions = real(m);
        check(instructions.size() == 8 && m.tryCatchBlocks.isEmpty(), "Emitted override is one straight-line delegation with no handlers");
        for (int i = 0; i <= 5; i++) check(instructions.get(i) instanceof VarInsnNode v && v.var == i && v.getOpcode() == (i == 5 ? DLOAD : ALOAD), "Emitted invocation preserves original argument slot " + i);
        check(instructions.get(6) instanceof MethodInsnNode c && c.getOpcode() == INVOKESPECIAL && c.owner.equals(FarmlandProtectionProvider.PARENT) && c.name.equals("fallOn") && c.desc.equals(FarmlandProtectionProvider.FALL) && !c.itf, "Exactly one native superclass call with original descriptor");
        check(instructions.get(7).getOpcode() == RETURN, "Normal return follows native fall handling");
        byte[] emitted = bytes(patched); Files.write(Path.of(args[3]), emitted);
        var emittedNode = node(emitted);
        for (var part : emittedNode.methods) if ((part.access & (ACC_ABSTRACT | ACC_NATIVE)) == 0) new Analyzer<>(new BasicVerifier()).analyze(emittedNode.name, part);
        check(true, "ASM BasicVerifier accepts all methods of the emitted real RU class");
        patched.methods.set(patched.methods.indexOf(m), method(original));
        check(Arrays.equals(bytes(original), bytes(patched)), "Restoring fallOn restores the whole original class; every other member remains unchanged");
        byte[] wrong = digest.clone(); wrong[0] ^= 1;
        rejects(raw, wrong, n -> {}, "Unknown initial hash rejected");
        rejects(raw, digest, n -> n.name += "Other", "Wrong class name rejected");
        rejects(raw, digest, n -> n.superName = "unrelated/Parent", "Changed superclass rejected");
        rejects(raw, digest, n -> n.methods.remove(method(n)), "Missing override rejected");
        rejects(raw, digest, n -> n.methods.add(method(n)), "Duplicate override rejected");
        rejects(raw, digest, n -> method(n).desc = "()V", "Changed descriptor rejected");
        for (int access : new int[]{ACC_PRIVATE, ACC_PUBLIC | ACC_STATIC, ACC_PUBLIC | ACC_NATIVE, ACC_PUBLIC | ACC_ABSTRACT})
            rejects(raw, digest, n -> method(n).access = access, "Changed access rejected: " + access);
        rejects(raw, digest, n -> {
            var labels = new ArrayList<LabelNode>();
            for (var i : method(n).instructions) if (i instanceof LabelNode l) labels.add(l);
            method(n).tryCatchBlocks.add(new TryCatchBlockNode(labels.getFirst(), labels.getLast(), labels.getLast(), null));
        }, "Exception handlers rejected");
        rejects(raw, digest, n -> call(n, "turnToDirt").owner = "unrelated/Block", "Changed conversion owner rejected");
        rejects(raw, digest, n -> call(n, "turnToDirt").desc = "()V", "Changed conversion signature rejected");
        rejects(raw, digest, n -> call(n, "turnToDirt").setOpcode(INVOKEVIRTUAL), "Changed conversion invocation rejected");
        rejects(raw, digest, n -> call(n, "turnToDirt").itf = true, "Interface conversion rejected");
        rejects(raw, digest, n -> method(n).instructions.remove(call(n, "turnToDirt")), "Missing conversion rejected");
        rejects(raw, digest, n -> method(n).instructions.insert(call(n, "turnToDirt").clone(Map.of())), "Duplicate conversion rejected");
        rejects(raw, digest, n -> call(n, "fallOn").owner = "unrelated/Block", "Changed superclass invocation owner rejected");
        rejects(raw, digest, n -> call(n, "fallOn").desc = "()V", "Changed superclass signature rejected");
        rejects(raw, digest, n -> call(n, "fallOn").setOpcode(INVOKEVIRTUAL), "Changed superclass invocation kind rejected");
        rejects(raw, digest, n -> call(n, "fallOn").itf = true, "Interface superclass invocation rejected");
        rejects(raw, digest, n -> method(n).instructions.remove(call(n, "fallOn")), "Missing superclass invocation rejected");
        rejects(raw, digest, n -> method(n).instructions.insert(call(n, "fallOn").clone(Map.of())), "Duplicate superclass invocation rejected");
        rejects(raw, digest, n -> ((VarInsnNode)call(n, "fallOn").getPrevious()).var = 4, "Changed double argument slot rejected");
        rejects(raw, digest, n -> method(n).instructions.insert(call(n, "fallOn"), new InsnNode(NOP)), "Additional action after superclass invocation rejected");
        rejects(raw, digest, n -> method(n).instructions.insert(new InsnNode(RETURN)), "Additional return rejected");
        rejects(raw, digest, n -> FarmlandProtectionProvider.rewrite(n), "Double application rejected");
        nativeParentEvidence(args[1], args[2]);
        var report = new LinkedHashMap<String, Object>(); report.put("status", "PASS"); report.put("checks", checks);
        report.put("evidence", evidence); report.put("originalClassSha256", sha(raw)); report.put("emittedClassSha256", sha(emitted));
        report.put("scope", "Actual installed RU class transformation, structural/rejection checks and original native parent/event bytecode. Real entity/soil gameplay belongs to separate native QA.");
        Files.writeString(Path.of(args[4]), new GsonBuilder().setPrettyPrinting().create().toJson(report));
        System.out.println("PASS " + checks + " targeted farmland transformation checks");
    }
}
