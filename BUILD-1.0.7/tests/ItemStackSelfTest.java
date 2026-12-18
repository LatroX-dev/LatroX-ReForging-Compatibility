import java.lang.reflect.InvocationTargetException;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.function.Consumer;
import java.util.zip.ZipFile;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import org.objectweb.asm.tree.analysis.*;
import net.neoforged.neoforgespi.transformation.ClassProcessor;
import net.latrox.reforging.kjscomponents.ItemStackSelfProvider;
import com.google.gson.GsonBuilder;

/** Actual original KubeJS transformation plus JVM dispatch of its original default bodies. */
public final class ItemStackSelfTest implements Opcodes {
    static int checks;
    static final List<String> evidence = new ArrayList<>();
    static final String TARGET = ItemStackSelfProvider.TARGET, STACK = ItemStackSelfProvider.STACK;
    static final String HOLDER = ItemStackSelfProvider.HOLDER, API = ItemStackSelfProvider.STACK_API;
    static final String BASE = ItemStackSelfProvider.HOLDER_API, HMIXIN = ItemStackSelfProvider.HOLDER_MIXIN;
    static final String SD = ItemStackSelfProvider.STACK_DESC, HD = ItemStackSelfProvider.HOLDER_DESC;
    static void check(boolean ok, String label) { if (!ok) throw new AssertionError(label); checks++; evidence.add(label); }
    static byte[] read(String jar, String name) throws Exception {
        try (var z = new ZipFile(jar)) { return z.getInputStream(z.getEntry(name + ".class")).readAllBytes(); }
    }
    static byte[] digest(byte[] raw) throws Exception { return MessageDigest.getInstance("SHA-256").digest(raw); }
    static String sha(byte[] raw) throws Exception { return HexFormat.of().formatHex(digest(raw)); }
    static ClassNode node(byte[] raw) { var n = new ClassNode(); new ClassReader(raw).accept(n, 0); return n; }
    static byte[] bytes(ClassNode n) { var w = new ClassWriter(ClassWriter.COMPUTE_MAXS); n.accept(w); return w.toByteArray(); }
    static MethodNode self(ClassNode n, String desc) {
        return n.methods.stream().filter(m -> m.name.equals("kjs$self") && m.desc.equals(desc)).findFirst().orElseThrow();
    }
    static MethodNode cloneMethod(MethodNode m) {
        var copy = new MethodNode(m.access, m.name, m.desc, m.signature, m.exceptions.toArray(String[]::new));
        m.accept(copy); return copy;
    }
    static List<AbstractInsnNode> real(MethodNode m) {
        var out = new ArrayList<AbstractInsnNode>(); for (var i : m.instructions) if (i.getOpcode() >= 0) out.add(i); return out;
    }
    static ClassProcessor.ComputeFlags apply(ClassNode n, byte[] initial, List<String> audit) {
        return new ItemStackSelfProvider.Processor().processClass(new ClassProcessor.TransformationContext(
            Type.getObjectType(n.name), n, false, (message, args) -> audit.add(message), () -> initial));
    }
    static void rejects(byte[] raw, byte[] initial, Consumer<ClassNode> mutate, String label) {
        var n = node(raw); mutate.accept(n); var before = bytes(n); var audit = new ArrayList<String>();
        try { apply(n, initial, audit); }
        catch (IllegalStateException expected) {
            check(Arrays.equals(before, bytes(n)) && audit.isEmpty(), label + "; no mutation/success audit"); return;
        }
        throw new AssertionError("Accepted " + label);
    }
    static AnnotationNode mixin(ClassNode n) {
        return n.invisibleAnnotations.stream().filter(a -> a.desc.equals("Lorg/spongepowered/asm/mixin/Mixin;")).findFirst().orElseThrow();
    }
    static void verifier(ClassNode n) throws Exception {
        for (var m : n.methods) if ((m.access & (ACC_ABSTRACT | ACC_NATIVE)) == 0) new Analyzer<>(new BasicVerifier()).analyze(n.name, m);
    }
    static ClassNode shell(String name, boolean iface, String... parents) {
        var n = new ClassNode(); n.version = V21; n.name = name; n.superName = "java/lang/Object";
        n.access = ACC_PUBLIC | (iface ? ACC_INTERFACE | ACC_ABSTRACT : ACC_SUPER);
        n.interfaces = new ArrayList<>(List.of(parents)); return n;
    }
    static void constructor(ClassNode n) {
        var m = new MethodNode(ACC_PUBLIC, "<init>", "()V", null, null);
        m.instructions.add(new VarInsnNode(ALOAD, 0));
        m.instructions.add(new MethodInsnNode(INVOKESPECIAL, n.superName, "<init>", "()V", false));
        m.instructions.add(new InsnNode(RETURN)); n.methods.add(m);
    }
    /** Only irrelevant API members are omitted. Every competing self body is copied unchanged. */
    static Map<String, byte[]> hierarchy(Map<String, byte[]> raw, ClassNode fixed, boolean patched) throws Exception {
        var base = shell(BASE, true); base.methods.add(cloneMethod(self(node(raw.get(BASE)), HD)));
        var api = shell(API, true, BASE);
        api.methods.add(cloneMethod(self(node(raw.get(API)), SD)));
        api.methods.add(cloneMethod(self(node(raw.get(API)), HD)));
        // Models the original interface mixin merge: the native holder extends the API
        // and receives exactly the self default from MutableDataComponentHolderMixin.
        var holder = shell(HOLDER, true, BASE);
        holder.methods.add(cloneMethod(self(node(raw.get(HMIXIN)), HD)));
        var stack = shell(STACK, false, API, HOLDER); constructor(stack);
        if (patched) for (String desc : List.of(SD, HD)) {
            var m = cloneMethod(self(fixed, desc));
            // Mixin's owner remapping when merging a method onto its target class.
            for (var i : m.instructions) if (i instanceof MethodInsnNode c && c.owner.equals(TARGET)) c.owner = STACK;
            stack.methods.add(m);
        }
        var exception = shell("dev/latvian/mods/kubejs/core/NoMixinException", false);
        exception.superName = "java/lang/RuntimeException"; constructor(exception);
        var caller = shell("test/NativeSelfDispatch", false);
        String[][] calls = {{"classHolder", STACK, HD}, {"typedClass", STACK, SD},
            {"stackInterfaceHolder", API, HD}, {"stackInterfaceTyped", API, SD},
            {"nativeHolderInterface", HOLDER, HD}, {"baseHolderInterface", BASE, HD}};
        for (var call : calls) {
            boolean iface = !call[1].equals(STACK);
            var m = new MethodNode(ACC_PUBLIC | ACC_STATIC, call[0], "(Ljava/lang/Object;)Ljava/lang/Object;", null, null);
            m.instructions.add(new VarInsnNode(ALOAD, 0)); m.instructions.add(new TypeInsnNode(CHECKCAST, call[1]));
            m.instructions.add(new MethodInsnNode(iface ? INVOKEINTERFACE : INVOKEVIRTUAL, call[1], "kjs$self", call[2], iface));
            m.instructions.add(new InsnNode(ARETURN)); caller.methods.add(m);
        }
        var map = new LinkedHashMap<String, byte[]>();
        for (var n : List.of(base, api, holder, stack, exception, caller)) {
            byte[] encoded = bytes(n); verifier(node(encoded)); map.put(n.name.replace('/', '.'), encoded);
        }
        return map;
    }
    static final class Isolated extends ClassLoader {
        final Map<String, byte[]> definitions;
        Isolated(Map<String, byte[]> definitions) { super(ItemStackSelfTest.class.getClassLoader()); this.definitions = definitions; }
        @Override protected synchronized Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            Class<?> result = findLoadedClass(name);
            if (result == null) {
                var b = definitions.get(name);
                result = b == null ? super.loadClass(name, false) : defineClass(name, b, 0, b.length);
            }
            if (resolve) resolveClass(result); return result;
        }
    }
    static void jvmEvidence(Map<String, byte[]> originals, ClassNode patched) throws Exception {
        var before = new Isolated(hierarchy(originals, patched, false));
        Object old = before.loadClass(STACK.replace('/', '.')).getConstructor().newInstance();
        var beforeCaller = before.loadClass("test.NativeSelfDispatch");
        check(beforeCaller.getMethod("typedClass", Object.class).invoke(null, old) == old,
            "Original covariant typed default returns this before the conflicting holder dispatch");
        for (String route : List.of("classHolder", "stackInterfaceHolder", "nativeHolderInterface", "baseHolderInterface")) {
            try { beforeCaller.getMethod(route, Object.class).invoke(null, old); }
            catch (InvocationTargetException expected) {
                check(expected.getCause() instanceof IncompatibleClassChangeError,
                    "Actual JVM rejects original conflicting defaults through " + route + ": " + expected.getCause().getClass().getSimpleName());
                continue;
            }
            throw new AssertionError("Original default conflict was not reproduced through " + route);
        }
        var after = new Isolated(hierarchy(originals, patched, true));
        Object fresh = after.loadClass(STACK.replace('/', '.')).getConstructor().newInstance();
        var caller = after.loadClass("test.NativeSelfDispatch");
        for (String route : List.of("classHolder", "typedClass", "stackInterfaceHolder", "stackInterfaceTyped", "nativeHolderInterface", "baseHolderInterface"))
            check(caller.getMethod(route, Object.class).invoke(null, fresh) == fresh,
                "Actual JVM resolves transformed original method bodies to exact same instance through " + route);
        evidence.add("Isolated JVM uses verbatim self bodies from original ItemStackKJS, MutableDataComponentHolderKJS and MutableDataComponentHolderMixin; target merge owner mapping is explicit. Unrelated API members are omitted; this is not a claim of full native Mixin launch acceptance.");
    }
    public static void main(String[] args) throws Exception {
        var originals = new LinkedHashMap<String, byte[]>();
        for (var name : List.of(TARGET, API, BASE, HMIXIN)) {
            byte[] raw = read(args[0], name); originals.put(name, raw);
            check(sha(raw).equals(ItemStackSelfProvider.HASHES.get(name)), "Reviewed actual original SHA matches " + name);
            var processor = new ItemStackSelfProvider.Processor();
            check(processor.handlesClass(new ClassProcessor.SelectionContext(Type.getObjectType(name), false)), "Select reviewed class " + name);
            check(!processor.handlesClass(new ClassProcessor.SelectionContext(Type.getObjectType(name), true)), "Reject empty class " + name);
            byte[] wrong = digest(raw); wrong[0] ^= 1;
            rejects(raw, wrong, n -> {}, "Unknown original hash rejected for " + name);
            rejects(raw, digest(raw), n -> n.name += "Changed", "Unknown class name rejected for " + name);
        }
        var processor = new ItemStackSelfProvider.Processor();
        check(!processor.handlesClass(new ClassProcessor.SelectionContext(Type.getObjectType("unrelated/Stack"), false)), "Unrelated class unselected");
        for (String name : List.of(API, BASE, HMIXIN)) {
            var raw = originals.get(name); var n = node(raw); var audit = new ArrayList<String>(); var before = bytes(n);
            check(apply(n, digest(raw), audit) == ClassProcessor.ComputeFlags.NO_REWRITE, "Related class is guard-only: " + name);
            check(Arrays.equals(before, bytes(n)) && audit.isEmpty(), "Related class retains all original bytes/methods: " + name);
            rejects(raw, digest(raw), x -> x.superName = "changed/Parent", "Related superclass change rejected: " + name);
            rejects(raw, digest(raw), x -> x.access &= ~ACC_INTERFACE, "Related non-interface rejected: " + name);
            rejects(raw, digest(raw), x -> x.methods.remove(self(x, HD)), "Missing holder self rejected: " + name);
            rejects(raw, digest(raw), x -> x.methods.add(cloneMethod(self(x, HD))), "Duplicate holder self rejected: " + name);
            for (int access : new int[]{ACC_PRIVATE, ACC_PUBLIC | ACC_STATIC, ACC_PUBLIC | ACC_ABSTRACT, ACC_PUBLIC | ACC_NATIVE})
                rejects(raw, digest(raw), x -> self(x, HD).access = access, "Changed holder self access rejected: " + name + "/" + access);
        }
        rejects(originals.get(API), digest(originals.get(API)), n -> n.interfaces.remove(BASE), "Missing mutable API parent rejected");
        rejects(originals.get(API), digest(originals.get(API)), n -> n.methods.remove(self(n, SD)), "Missing covariant typed default rejected");
        rejects(originals.get(HMIXIN), digest(originals.get(HMIXIN)), n -> n.interfaces.add("changed/Parent"), "Holder mixin hierarchy change rejected");
        rejects(originals.get(HMIXIN), digest(originals.get(HMIXIN)), n -> mixin(n).values.set(1, List.of(Type.getObjectType(STACK))), "Wrong holder Mixin target rejected");
        var raw = originals.get(TARGET); var patched = node(raw); var audit = new ArrayList<String>();
        check(apply(patched, digest(raw), audit) == ClassProcessor.ComputeFlags.COMPUTE_MAXS, "Target requests COMPUTE_MAXS");
        check(audit.size() == 1, "Target emits exactly one success audit");
        check(patched.methods.size() == node(raw).methods.size() + 2, "Exactly two concrete self methods added");
        var concrete = self(patched, SD); var bridge = self(patched, HD);
        check(concrete.access == ACC_PUBLIC && bridge.access == (ACC_PUBLIC | ACC_BRIDGE | ACC_SYNTHETIC), "Covariant concrete and synthetic bridge access are exact");
        for (var m : List.of(concrete, bridge)) {
            check(m.tryCatchBlocks.isEmpty() && m.maxLocals == 1 && m.maxStack == 1, "Straight-line single-receiver self body: " + m.desc);
            check(m.visibleAnnotations != null && m.visibleAnnotations.size() == 1 && m.visibleAnnotations.getFirst().desc.equals("Ldev/latvian/mods/rhino/util/HideFromJS;"), "HideFromJS retained for " + m.desc);
        }
        var ci = real(concrete); var bi = real(bridge);
        check(ci.size() == 3 && ci.get(0) instanceof VarInsnNode v && v.var == 0 && v.getOpcode() == ALOAD
            && ci.get(1) instanceof TypeInsnNode cast && cast.getOpcode() == CHECKCAST && cast.desc.equals(STACK)
            && ci.get(2).getOpcode() == ARETURN, "Concrete typed self returns only this cast to native ItemStack");
        check(bi.size() == 3 && bi.get(0) instanceof VarInsnNode v && v.var == 0 && v.getOpcode() == ALOAD
            && bi.get(1) instanceof MethodInsnNode call && call.getOpcode() == INVOKEVIRTUAL && !call.itf && call.owner.equals(TARGET) && call.name.equals("kjs$self") && call.desc.equals(SD)
            && bi.get(2).getOpcode() == ARETURN, "Bridge invokes exactly the new concrete typed self and returns it");
        byte[] emitted = bytes(patched); verifier(node(emitted)); check(true, "ASM BasicVerifier accepts every concrete method in the real transformed original mixin");
        Files.write(Path.of(args[1]), emitted);
        var reverted = node(emitted); reverted.methods.removeIf(m -> m.name.equals("kjs$self"));
        check(Arrays.equals(bytes(node(raw)), bytes(reverted)), "Removing the two added methods restores the entire original class");
        rejects(raw, digest(raw), n -> n.superName = "changed/Parent", "Changed target parent rejected");
        rejects(raw, digest(raw), n -> n.interfaces.add(BASE), "Changed target interface list rejected");
        rejects(raw, digest(raw), n -> n.access |= ACC_INTERFACE, "Interface target rejected");
        rejects(raw, digest(raw), n -> n.access &= ~ACC_PUBLIC, "Non-public target rejected");
        rejects(raw, digest(raw), n -> n.access &= ~ACC_ABSTRACT, "Concrete target mixin rejected");
        rejects(raw, digest(raw), n -> n.invisibleAnnotations.clear(), "Missing Mixin annotation rejected");
        rejects(raw, digest(raw), n -> n.invisibleAnnotations.add(mixin(n)), "Duplicate Mixin annotation rejected");
        rejects(raw, digest(raw), n -> mixin(n).values.set(1, List.of(Type.getObjectType(HOLDER))), "Wrong ItemStack Mixin target rejected");
        rejects(raw, digest(raw), n -> mixin(n).values.addAll(List.of("priority", 900)), "Additional Mixin options rejected");
        rejects(raw, digest(raw), n -> n.methods.add(new MethodNode(ACC_PUBLIC, "kjs$self", "()Ljava/lang/Object;", null, null)), "Any pre-existing self declaration rejects stale patch");
        rejects(raw, digest(raw), ItemStackSelfProvider::rewrite, "Repeated transformation rejected");
        jvmEvidence(originals, patched);
        var report = new LinkedHashMap<String, Object>(); report.put("status", "PASS"); report.put("checks", checks); report.put("evidence", evidence);
        report.put("originalClassSha256", sha(raw)); report.put("emittedClassSha256", sha(emitted));
        report.put("scope", "Original KubeJS class transformation/rejections, full-method ASM verifier, and isolated real JVM default conflict/dispatch using original competing method bodies. Native Mixin/game acceptance remains separately required.");
        Files.writeString(Path.of(args[2]), new GsonBuilder().setPrettyPrinting().create().toJson(report));
        System.out.println("PASS " + checks + " targeted KubeJS ItemStack self checks");
    }
}
