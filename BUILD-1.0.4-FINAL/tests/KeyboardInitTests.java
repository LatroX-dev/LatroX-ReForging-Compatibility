package net.latrox.reforging.initsafety;

import com.google.gson.GsonBuilder;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.jar.JarFile;
import net.neoforged.neoforgespi.transformation.*;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import org.objectweb.asm.tree.analysis.*;

/** Executes the actual original/transformed native keyPress prologue using tiny game-class fixtures.
 * The remaining native method is compared unchanged and ASM-verified, not gameplay-executed.
 * This is not a Minecraft launch; early-loading input and normal controls still need live acceptance. */
public final class KeyboardInitTests implements Opcodes {
    private static final String TARGET = KeyboardInitProvider.TARGET;
    private static final String MC = KeyboardInitProvider.MINECRAFT;
    private static final String TRACKER = KeyboardInitProvider.TRACKER;
    private static final String WINDOW = KeyboardInitProvider.WINDOW;
    private static final String KEY = "net/minecraft/client/input/KeyEvent";
    private static final List<String> checks = new ArrayList<>();

    public static void main(String[] args) throws Exception {
        if (args.length < 2) throw new IllegalArgumentException("KeyboardInitTests original-minecraft.jar output.json [expected-provider.jar]");
        Path jar = Path.of(args[0]);
        String beforeHash = sha(Files.readAllBytes(jar));
        Path providerLocation = Path.of(KeyboardInitProvider.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        if (args.length > 2) check(Files.isSameFile(providerLocation, Path.of(args[2])), "provider loaded from final candidate JAR");
        List<ClassProcessor> processors = new ArrayList<>();
        new KeyboardInitProvider().createProcessors(null, processors::add);
        check(processors.size() == 1, "one provider creates one processor");
        ClassProcessor processor = processors.getFirst();
        check(processor.runsBefore().contains(ClassProcessorIds.MIXIN), "processor runs before mixins");
        check(processor.handlesClass(new ClassProcessor.SelectionContext(Type.getObjectType(TARGET), false)), "native keyboard target selected");
        check(!processor.handlesClass(new ClassProcessor.SelectionContext(Type.getObjectType(TARGET), true)), "missing client class ignored");
        check(!processor.handlesClass(new ClassProcessor.SelectionContext(Type.getObjectType("net/minecraft/server/MinecraftServer"), false)), "server class ignored");
        check(!processor.handlesClass(new ClassProcessor.SelectionContext(Type.getObjectType("net/minecraft/client/MouseHandler"), false)), "unrelated input handler ignored");

        byte[] original;
        try (JarFile input = new JarFile(jar.toFile())) {
            original = classBytes(input, TARGET);
            verifyPremises(read(classBytes(input, MC)), read(classBytes(input, TRACKER)));
        }
        ClassNode untouched = read(original), fixed = read(original);
        processor.processClass(new ClassProcessor.TransformationContext(Type.getObjectType(TARGET), fixed, false,
                (message, data) -> {}, () -> digest(original)));
        check(!Arrays.equals(bytes(untouched), bytes(fixed)), "actual native keyboard class transformed");
        int changed = 0;
        for (int i = 0; i < fixed.methods.size(); i++) {
            MethodNode oldMethod = untouched.methods.get(i), newMethod = fixed.methods.get(i);
            if (!Arrays.equals(methodBytes(oldMethod), methodBytes(newMethod))) {
                changed++;
                check(newMethod.name.equals("keyPress") && newMethod.desc.equals(KeyboardInitProvider.KEY_DESC), "only keyPress changed");
            }
            if ((newMethod.access & (ACC_ABSTRACT | ACC_NATIVE)) == 0) new Analyzer<>(new BasicVerifier()).analyze(fixed.name, newMethod);
        }
        check(changed == 1, "one changed native method; all methods pass ASM verification");
        ClassNode restored = read(bytes(fixed));
        MethodNode restoreMethod = method(restored, "keyPress");
        List<AbstractInsnNode> guardedCode = code(restoreMethod);
        for (int i = 12; i <= 15; i++) restoreMethod.instructions.remove(guardedCode.get(i));
        restoreMethod.instructions.remove(((JumpInsnNode) guardedCode.get(13)).label);
        check(Arrays.equals(methodBytes(method(untouched, "keyPress")), methodBytes(restoreMethod)),
                "removing only the four guard instructions restores the entire original method");
        byte[] once = bytes(fixed);
        check(!KeyboardInitProvider.rewrite(fixed) && Arrays.equals(once, bytes(fixed)), "second rewrite is an exact no-op");

        reject(original, n -> n.name = "example/Other", "wrong target rejected atomically");
        reject(original, n -> n.fields.removeIf(f -> f.name.equals("minecraft")), "missing Minecraft field rejected atomically");
        reject(original, n -> n.methods.removeIf(m -> m.name.equals("keyPress")), "missing keyPress rejected atomically");
        reject(original, n -> n.methods.add(copy(method(n, "keyPress"))), "ambiguous keyPress rejected atomically");
        reject(original, n -> method(n, "keyPress").desc = "(JIIII)V", "changed keyPress descriptor rejected atomically");
        reject(original, n -> method(n, "keyPress").access |= ACC_STATIC, "static keyPress rejected atomically");
        reject(original, n -> method(n, "keyPress").instructions.insert(new InsnNode(NOP)), "changed native prologue rejected atomically");
        reject(original, n -> code(method(n, "keyPress")).stream().filter(i -> i instanceof JumpInsnNode).map(i -> (JumpInsnNode)i).findFirst().orElseThrow().setOpcode(IFEQ), "changed window rejection rejected atomically");
        reject(original, n -> method(n, "keyPress").instructions.remove(inputCall(method(n, "keyPress"))), "missing input notification rejected atomically");
        reject(original, n -> {
            MethodNode m = method(n, "keyPress");
            MethodInsnNode call = inputCall(m);
            m.instructions.insert(call, new MethodInsnNode(INVOKEVIRTUAL, TRACKER, "onInputReceived", "()V", false));
        }, "ambiguous input notification rejected atomically");
        reject(original, n -> inputCall(method(n, "keyPress")).desc = "(I)V", "changed input notification descriptor rejected atomically");
        reject(original, n -> ((MethodInsnNode) code(method(n, "keyPress")).get(11)).name = "differentTracker", "changed tracker getter rejected atomically");
        reject(original, n -> ((FieldInsnNode) code(method(n, "keyPress")).get(15)).desc = "Ljava/lang/Object;", "changed continuation rejected atomically");
        reject(once, n -> ((JumpInsnNode) code(method(n, "keyPress")).get(13)).setOpcode(IFNULL), "malformed existing guard rejected atomically");
        reject(original, n -> {
            MethodNode m = method(n, "keyPress");
            LabelNode start = new LabelNode(), end = new LabelNode();
            m.instructions.insertBefore(inputCall(m), start);
            m.instructions.insert(inputCall(m), end);
            m.tryCatchBlocks.add(new TryCatchBlockNode(start, end, end, "java/lang/Throwable"));
        }, "handler over input hook rejected atomically");

        Fixture old = fixture(untouched);
        check(fails(old, 42, 1) instanceof NullPointerException, "original native prologue reproduces early null-tracker NPE");
        Fixture safe = fixture(fixed);
        for (int action : new int[] {0, 1, 2}) safe.invoke(42, action);
        check(safe.continued() == 0 && safe.calls() == 0, "premature release, press and repeat all stop before normal processing");
        safe.enableTracker();
        for (int action : new int[] {0, 1, 2}) safe.invoke(42, action);
        check(safe.continued() == 3 && safe.calls() == 3, "same handler resumes after initialization with exactly one notification per event");
        Fixture liveOriginal = fixture(untouched); liveOriginal.enableTracker(); liveOriginal.invoke(42, 1);
        Fixture liveFixed = fixture(fixed); liveFixed.enableTracker(); liveFixed.invoke(42, 1);
        check(liveOriginal.continued() == liveFixed.continued() && liveOriginal.calls() == liveFixed.calls(), "live original and guarded prologues behave identically");
        for (ClassNode node : List.of(untouched, fixed)) {
            Fixture wrongWindow = fixture(node); wrongWindow.invoke(99, 1);
            wrongWindow.enableTracker(); wrongWindow.invoke(99, 1);
            check(wrongWindow.calls() == 0 && wrongWindow.continued() == 0, "foreign window remains ignored with absent and live tracker " + (node == fixed ? "fixed" : "original"));
        }
        Fixture throwing = fixture(fixed); throwing.enableTracker();
        throwing.tracker.getClass().getField("fail").setBoolean(throwing.tracker, true);
        check(fails(throwing, 42, 1) instanceof IllegalStateException && throwing.continued() == 0, "real notification failures propagate; no catch-all masks errors");
        check(sha(Files.readAllBytes(jar)).equals(beforeHash), "original Minecraft archive unchanged");

        Map<String, Object> report = new LinkedHashMap<>();
        report.put("status", "PASS"); report.put("checkCount", checks.size()); report.put("checks", checks);
        report.put("providerLocation", providerLocation.toString());
        report.put("originalJar", jar.toString()); report.put("originalJarSha256", beforeHash);
        report.put("nativeKeyboardClassSha256", sha(original));
        report.put("scope", "Actual native keyPress prologue executed before/after transformation with isolated Minecraft, Window and FramerateLimitTracker fixtures. Full method remainder is preserved and ASM-verified, not executed. No game/window launch; startup input and normal controls require live acceptance.");
        Path output = Path.of(args[1]); Files.createDirectories(output.toAbsolutePath().getParent());
        Files.writeString(output, new GsonBuilder().setPrettyPrinting().create().toJson(report) + "\n");
        System.out.println("PASS " + checks.size() + " checks; native early-input NPE reproduced and guarded");
    }

    private static void verifyPremises(ClassNode minecraft, ClassNode tracker) {
        MethodNode getter = method(minecraft, "getFramerateLimitTracker");
        List<AbstractInsnNode> g = code(getter);
        check(getter.desc.equals("()L" + TRACKER + ";") && g.size() == 3
                && g.get(0) instanceof VarInsnNode v && v.getOpcode() == ALOAD && v.var == 0
                && g.get(1) instanceof FieldInsnNode f && f.getOpcode() == GETFIELD && f.owner.equals(MC)
                && f.name.equals("framerateLimitTracker") && f.desc.equals("L" + TRACKER + ";")
                && g.get(2).getOpcode() == ARETURN, "native getter returns the uninitialized-capable tracker field directly");
        MethodNode constructor = method(minecraft, "<init>");
        List<AbstractInsnNode> c = code(constructor);
        int setup = -1, finish = -1, assign = -1;
        for (int i = 0; i < c.size(); i++) {
            if (c.get(i) instanceof MethodInsnNode m && m.owner.equals(TARGET) && m.name.equals("setup")) setup = i;
            if (c.get(i) instanceof MethodInsnNode m && m.owner.equals("net/neoforged/neoforge/client/loading/ClientModLoader") && m.name.equals("finish")) finish = i;
            if (c.get(i) instanceof FieldInsnNode f && f.getOpcode() == PUTFIELD && f.owner.equals(MC) && f.name.equals("framerateLimitTracker")) assign = i;
        }
        check(setup >= 0 && finish > setup && assign > finish, "native keyboard callbacks are registered before mod-loading wait and tracker assignment");
        List<AbstractInsnNode> t = code(method(tracker, "onInputReceived"));
        check(t.size() == 4 && t.get(1) instanceof MethodInsnNode m && m.getOpcode() == INVOKESTATIC
                && m.owner.equals("net/minecraft/util/Util") && m.name.equals("getMillis") && m.desc.equals("()J")
                && t.get(2) instanceof FieldInsnNode f && f.getOpcode() == PUTFIELD && f.owner.equals(TRACKER)
                && f.name.equals("latestInputTime") && f.desc.equals("J") && t.get(3).getOpcode() == RETURN,
                "native notification only records the latest input timestamp");
    }

    private record Fixture(Object keyboard, Object minecraft, Object tracker, Method keyPress) {
        void invoke(long window, int action) throws Exception { keyPress.invoke(keyboard, window, action, null); }
        void enableTracker() throws Exception { minecraft.getClass().getField("tracker").set(minecraft, tracker); }
        int continued() throws Exception { return keyboard.getClass().getField("continued").getInt(keyboard); }
        int calls() throws Exception { return tracker.getClass().getField("calls").getInt(tracker); }
    }

    private static Fixture fixture(ClassNode nativeClass) throws Exception {
        Map<String, byte[]> classes = new HashMap<>();
        ClassNode window = skeleton(WINDOW); addField(window, "id", "J"); getter(window, "handle", "id", "J", LRETURN);
        classes.put(WINDOW.replace('/', '.'), computedBytes(window));
        ClassNode tracker = skeleton(TRACKER); addField(tracker, "calls", "I"); addField(tracker, "fail", "Z");
        MethodNode notify = new MethodNode(ACC_PUBLIC, "onInputReceived", "()V", null, null);
        LabelNode okay = new LabelNode(); notify.instructions.add(new VarInsnNode(ALOAD, 0));
        notify.instructions.add(new FieldInsnNode(GETFIELD, TRACKER, "fail", "Z")); notify.instructions.add(new JumpInsnNode(IFEQ, okay));
        notify.instructions.add(new TypeInsnNode(NEW, "java/lang/IllegalStateException")); notify.instructions.add(new InsnNode(DUP));
        notify.instructions.add(new MethodInsnNode(INVOKESPECIAL, "java/lang/IllegalStateException", "<init>", "()V", false));
        notify.instructions.add(new InsnNode(ATHROW)); notify.instructions.add(okay); increment(notify, TRACKER, "calls");
        notify.instructions.add(new InsnNode(RETURN)); tracker.methods.add(notify);
        classes.put(TRACKER.replace('/', '.'), computedBytes(tracker));
        ClassNode minecraft = skeleton(MC); addField(minecraft, "window", "L" + WINDOW + ";"); addField(minecraft, "tracker", "L" + TRACKER + ";");
        getter(minecraft, "getWindow", "window", "L" + WINDOW + ";", ARETURN);
        getter(minecraft, "getFramerateLimitTracker", "tracker", "L" + TRACKER + ";", ARETURN);
        classes.put(MC.replace('/', '.'), computedBytes(minecraft));
        classes.put(KEY.replace('/', '.'), computedBytes(skeleton(KEY)));
        ClassNode keyboard = skeleton(TARGET); addField(keyboard, "minecraft", "L" + MC + ";"); addField(keyboard, "continued", "I");
        MethodNode nativeMethod = method(nativeClass, "keyPress");
        MethodNode prefix = new MethodNode(ACC_PRIVATE, "keyPress", nativeMethod.desc, null, null);
        Map<LabelNode, LabelNode> labels = new IdentityHashMap<>();
        for (AbstractInsnNode i : nativeMethod.instructions) if (i instanceof LabelNode label) labels.put(label, new LabelNode());
        MethodInsnNode last = inputCall(nativeMethod);
        for (AbstractInsnNode i : nativeMethod.instructions) {
            if (!(i instanceof FrameNode) && !(i instanceof LineNumberNode)) prefix.instructions.add(i.clone(labels));
            if (i == last) break;
        }
        increment(prefix, TARGET, "continued"); prefix.instructions.add(new InsnNode(RETURN));
        LabelNode nativeExit = ((JumpInsnNode) code(nativeMethod).get(8)).label;
        prefix.instructions.add(labels.get(nativeExit)); prefix.instructions.add(new InsnNode(RETURN));
        keyboard.methods.add(prefix);
        classes.put(TARGET.replace('/', '.'), computedBytes(keyboard));
        ClassLoader loader = new ClassLoader(KeyboardInitTests.class.getClassLoader()) {
            @Override protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
                byte[] data = classes.get(name);
                if (data == null) return super.loadClass(name, resolve);
                synchronized (getClassLoadingLock(name)) {
                    Class<?> found = findLoadedClass(name);
                    if (found == null) found = defineClass(name, data, 0, data.length);
                    if (resolve) resolveClass(found);
                    return found;
                }
            }
        };
        Object w = loader.loadClass(WINDOW.replace('/', '.')).getConstructor().newInstance(); w.getClass().getField("id").setLong(w, 42);
        Object m = loader.loadClass(MC.replace('/', '.')).getConstructor().newInstance(); m.getClass().getField("window").set(m, w);
        Object t = loader.loadClass(TRACKER.replace('/', '.')).getConstructor().newInstance();
        Class<?> k = loader.loadClass(TARGET.replace('/', '.')); Object instance = k.getConstructor().newInstance();
        k.getField("minecraft").set(instance, m);
        Method invoke = k.getDeclaredMethod("keyPress", long.class, int.class, loader.loadClass(KEY.replace('/', '.'))); invoke.setAccessible(true);
        return new Fixture(instance, m, t, invoke);
    }

    private static Throwable fails(Fixture fixture, long window, int action) throws Exception {
        try { fixture.invoke(window, action); return null; } catch (InvocationTargetException error) { return error.getCause(); }
    }
    private static void increment(MethodNode method, String owner, String name) {
        method.instructions.add(new VarInsnNode(ALOAD, 0)); method.instructions.add(new InsnNode(DUP));
        method.instructions.add(new FieldInsnNode(GETFIELD, owner, name, "I")); method.instructions.add(new InsnNode(ICONST_1));
        method.instructions.add(new InsnNode(IADD)); method.instructions.add(new FieldInsnNode(PUTFIELD, owner, name, "I"));
    }
    private static void addField(ClassNode node, String name, String desc) { node.fields.add(new FieldNode(ACC_PUBLIC, name, desc, null, null)); }
    private static void getter(ClassNode node, String name, String field, String desc, int returnOpcode) {
        MethodNode m = new MethodNode(ACC_PUBLIC, name, "()" + desc, null, null);
        m.instructions.add(new VarInsnNode(ALOAD, 0)); m.instructions.add(new FieldInsnNode(GETFIELD, node.name, field, desc));
        m.instructions.add(new InsnNode(returnOpcode)); node.methods.add(m);
    }
    private static ClassNode skeleton(String name) {
        ClassNode node = new ClassNode(); node.version = V25; node.access = ACC_PUBLIC; node.name = name; node.superName = "java/lang/Object";
        MethodNode constructor = new MethodNode(ACC_PUBLIC, "<init>", "()V", null, null);
        constructor.instructions.add(new VarInsnNode(ALOAD, 0)); constructor.instructions.add(new MethodInsnNode(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false));
        constructor.instructions.add(new InsnNode(RETURN)); node.methods.add(constructor); return node;
    }
    private static void reject(byte[] original, java.util.function.Consumer<ClassNode> mutation, String name) {
        ClassNode node = read(original); mutation.accept(node); byte[] before = bytes(node);
        boolean rejected = false; try { KeyboardInitProvider.rewrite(node); } catch (IllegalStateException expected) { rejected = true; }
        check(rejected && Arrays.equals(before, bytes(node)), name);
    }
    private static List<AbstractInsnNode> code(MethodNode method) { return Arrays.stream(method.instructions.toArray()).filter(i -> i.getOpcode() >= 0).toList(); }
    private static MethodInsnNode inputCall(MethodNode method) { return Arrays.stream(method.instructions.toArray()).filter(i -> i instanceof MethodInsnNode m && m.owner.equals(TRACKER) && m.name.equals("onInputReceived")).map(i -> (MethodInsnNode)i).findFirst().orElseThrow(); }
    private static MethodNode method(ClassNode node, String name) { return node.methods.stream().filter(m -> m.name.equals(name)).findFirst().orElseThrow(); }
    private static MethodNode copy(MethodNode method) { MethodNode result = new MethodNode(method.access, method.name, method.desc, method.signature, method.exceptions.toArray(String[]::new)); method.accept(result); return result; }
    private static byte[] classBytes(JarFile jar, String name) throws Exception { return jar.getInputStream(jar.getJarEntry(name + ".class")).readAllBytes(); }
    private static ClassNode read(byte[] data) { ClassNode node = new ClassNode(); new ClassReader(data).accept(node, 0); return node; }
    private static byte[] bytes(ClassNode node) { ClassWriter writer = new ClassWriter(0); node.accept(writer); return writer.toByteArray(); }
    private static byte[] computedBytes(ClassNode node) { ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS); node.accept(writer); return writer.toByteArray(); }
    private static byte[] methodBytes(MethodNode method) { ClassNode node = skeleton(TARGET); node.methods.clear(); node.methods.add(copy(method)); return bytes(node); }
    private static void check(boolean success, String name) { if (!success) throw new AssertionError(name); checks.add(name); }
    private static byte[] digest(byte[] data) { try { return MessageDigest.getInstance("SHA-256").digest(data); } catch (Exception error) { throw new RuntimeException(error); } }
    private static String sha(byte[] data) { return HexFormat.of().formatHex(digest(data)); }
}
