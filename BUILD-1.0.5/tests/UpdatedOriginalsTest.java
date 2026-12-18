import java.io.*;
import java.lang.reflect.Method;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.zip.*;
import java.util.function.*;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import org.objectweb.asm.tree.analysis.*;
import net.neoforged.neoforgespi.transformation.ClassProcessor;
import net.latrox.reforging.currency.CurrencyVisualProvider;
import net.latrox.reforging.viewertransform.ViewerCompatProvider;
import com.google.gson.GsonBuilder;

/** Exercises the final providers against actual, unmodified upstream class bytes. */
public final class UpdatedOriginalsTest implements Opcodes {
    static int checks;
    static int probes;
    static final String QUEST = "dev/tysontheember/embersquesting/client/ui/QuestScreen";
    static final String FILTER = "mezz/jei/gui/ingredients/IngredientFilter";
    static final List<String> evidence = new ArrayList<>();
    static void require(boolean ok, String name) {
        if (!ok) throw new AssertionError(name);
        checks++;
        evidence.add(name);
    }
    interface Checked { void run() throws Exception; }
    static void rejects(Checked action, String name) throws Exception {
        try { action.run(); } catch (IllegalStateException expected) { require(true, name); return; }
        throw new AssertionError("Did not reject: " + name);
    }
    static byte[] hash(byte[] bytes) throws Exception { return MessageDigest.getInstance("SHA-256").digest(bytes); }
    static ClassNode node(byte[] bytes) { var n = new ClassNode(); new ClassReader(bytes).accept(n, 0); return n; }
    static MethodNode method(ClassNode node, String name, String desc) {
        return node.methods.stream().filter(m -> m.name.equals(name) && m.desc.equals(desc)).findFirst().orElseThrow();
    }
    static byte[] find(byte[] jar, String name) throws Exception {
        var nested = new ArrayList<byte[]>();
        try (var z = new ZipInputStream(new ByteArrayInputStream(jar))) {
            for (ZipEntry e; (e = z.getNextEntry()) != null;) {
                if (e.getName().equals(name + ".class")) return z.readAllBytes();
                if (e.getName().endsWith(".jar")) nested.add(z.readAllBytes());
            }
        }
        for (byte[] child : nested) {
            byte[] found = find(child, name);
            if (found != null) return found;
        }
        return null;
    }
    static void apply(ClassProcessor processor, ClassNode node, byte[] original) throws Exception {
        var hash = hash(original);
        processor.processClass(new ClassProcessor.TransformationContext(
            Type.getObjectType(node.name), node, false, (message, args) -> {}, () -> hash));
    }
    static void rejectHash(ClassProcessor processor, byte[] original, String name) throws Exception {
        byte[] wrong = original.clone(); wrong[wrong.length - 1] ^= 1;
        rejects(() -> apply(processor, node(original), wrong), name + " unknown original hash");
    }
    static void analyze(ClassNode node, MethodNode method, String label) throws Exception {
        // Recompute maxima as FML requests; BasicVerifier checks instruction/stack/local
        // consistency without initializing Minecraft or depending on a fabricated class hierarchy.
        var writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        node.accept(writer);
        ClassNode emitted = node(writer.toByteArray());
        MethodNode selected = method(emitted, method.name, method.desc);
        new Analyzer<>(new BasicVerifier()).analyze(emitted.name, selected);
        require(true, label + " emitted instruction/stack verification");
    }
    static long count(MethodNode method, Predicate<AbstractInsnNode> predicate) {
        long n = 0; for (var ins : method.instructions) if (predicate.test(ins)) n++; return n;
    }
    static AbstractInsnNode nextOp(AbstractInsnNode node) {
        do { node = node.getNext(); } while (node != null && node.getOpcode() < 0);
        return node;
    }
    static Method walletProbe(ClassNode source) throws Exception {
        MethodNode header = method(source, "updateHeader", "()V");
        AbstractInsnNode first = null, last = null;
        for (var ins : header.instructions) {
            if (first == null && ins instanceof FieldInsnNode f && f.owner.equals(QUEST) && f.name.equals("balance")) {
                first = ins.getNext();
            } else if (first != null && ins instanceof MethodInsnNode call && call.name.equals("setDisplay")) {
                last = ins; break;
            }
        }
        if (first == null || last == null) throw new AssertionError("Native wallet expression missing");
        String probeName = "WalletExpression" + (++probes);
        var probe = new ClassNode(); probe.visit(V25, ACC_PUBLIC, probeName, null, "java/lang/Object", null);
        probe.fields.add(new FieldNode(ACC_PUBLIC, "bookId", "Ljava/lang/String;", null, null));
        var ctor = new MethodNode(ACC_PUBLIC, "<init>", "(Ljava/lang/String;)V", null, null);
        ctor.instructions.add(new VarInsnNode(ALOAD, 0));
        ctor.instructions.add(new MethodInsnNode(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false));
        ctor.instructions.add(new VarInsnNode(ALOAD, 0)); ctor.instructions.add(new VarInsnNode(ALOAD, 1));
        ctor.instructions.add(new FieldInsnNode(PUTFIELD, probeName, "bookId", "Ljava/lang/String;"));
        ctor.instructions.add(new InsnNode(RETURN)); probe.methods.add(ctor);
        var show = new MethodNode(ACC_PUBLIC, "show", "(ZZ)Z", null, null);
        var labels = new HashMap<LabelNode, LabelNode>();
        for (var ins = first; ins != last; ins = ins.getNext()) if (ins instanceof LabelNode label) labels.put(label, new LabelNode());
        for (var ins = first; ins != last; ins = ins.getNext()) {
            if (ins instanceof FrameNode || ins instanceof LineNumberNode) continue;
            AbstractInsnNode copy = ins.clone(labels);
            if (copy instanceof VarInsnNode v && v.getOpcode() == ILOAD && v.var == 5) v.var = 1;
            if (copy instanceof FieldInsnNode f && f.owner.equals(QUEST)) f.owner = probeName;
            if (copy instanceof MethodInsnNode m && m.owner.endsWith("/Money") && m.name.equals("enabled")) copy = new VarInsnNode(ILOAD, 2);
            show.instructions.add(copy);
        }
        show.instructions.add(new InsnNode(IRETURN)); probe.methods.add(show);
        var writer = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS); probe.accept(writer);
        byte[] bytes = writer.toByteArray();
        Class<?> type = new ClassLoader(UpdatedOriginalsTest.class.getClassLoader()) {
            Class<?> define() { return defineClass(probeName, bytes, 0, bytes.length); }
        }.define();
        return type.getMethod("show", boolean.class, boolean.class);
    }
    static boolean visible(Method probe, String book, boolean shop, boolean enabled) throws Exception {
        Object target = probe.getDeclaringClass().getConstructor(String.class).newInstance(book);
        return (Boolean) probe.invoke(target, shop, enabled);
    }
    static void currency(byte[] archive, String version) throws Exception {
        var processor = new CurrencyVisualProvider.Processor();
        for (String name : CurrencyVisualProvider.HASHES.keySet()) {
            byte[] original = find(archive, name); require(original != null, version + " original " + name);
            rejectHash(processor, original, version + " " + name);
            ClassNode transformed = node(original); apply(processor, transformed, original);
            if (name.equals(QUEST)) {
                Method before = walletProbe(node(original)), after = walletProbe(transformed);
                for (String book : Arrays.asList("main", "foreign", null)) for (boolean shop : List.of(false, true)) for (boolean enabled : List.of(false, true)) {
                    require(visible(before, book, shop, enabled) == (shop && enabled), version + " native wallet " + book + "/" + shop + "/" + enabled);
                    require(visible(after, book, shop, enabled) == ((shop || "main".equals(book)) && enabled), version + " patched wallet " + book + "/" + shop + "/" + enabled);
                }
                analyze(transformed, method(transformed, "updateHeader", "()V"), version + " wallet");
                ClassNode malformed = node(original);
                method(malformed, "updateHeader", "()V").instructions.iterator().forEachRemaining(ins -> {
                    if (ins instanceof VarInsnNode v && v.getOpcode() == ILOAD && v.var == 5) v.var = 12;
                });
                rejects(() -> apply(processor, malformed, original), version + " changed wallet local shape");
            } else if (name.endsWith("/MoneyReward") || name.endsWith("/MoneyTask")) {
                MethodNode icon = method(transformed, "icon", "()Lnet/minecraft/world/item/ItemStack;");
                require(count(icon, i -> i instanceof LdcInsnNode l && "reforging:rc_icon".equals(l.cst)) == 1, version + " RC model " + name);
                require(count(icon, i -> i instanceof FieldInsnNode f && f.name.equals("PAPER")) == 1, version + " transient paper icon " + name);
                analyze(transformed, icon, version + " icon " + name);
            } else if (name.endsWith("/Money")) {
                MethodNode text = method(transformed, "text", "(J)Lnet/minecraft/network/chat/MutableComponent;");
                require(count(text, i -> i instanceof LdcInsnNode l && "reforging:currency".equals(l.cst)) == 1, version + " explicit currency font");
                analyze(transformed, text, version + " currency font");
            } else {
                require(transformed.methods.stream().anyMatch(m -> m.name.equals("reforging$currencyFont")), version + " LDLib font selector present");
                for (MethodNode m : transformed.methods) if (m.name.equals("recompute") || m.name.equals("drawBackgroundAdditional") || m.name.startsWith("reforging$")) analyze(transformed, m, version + " LDLib " + m.name);
            }
        }
    }
    static void viewer(byte[] archive, String version) throws Exception {
        byte[] original = find(archive, FILTER); require(original != null, version + " original IngredientFilter");
        var processor = new ViewerCompatProvider.Processor(); rejectHash(processor, original, version);
        ClassNode transformed = node(original); apply(processor, transformed, original);
        require(transformed.interfaces.contains("net/latrox/reforging/viewer/IngredientFilterConfigAccess"), version + " accessor interface");
        MethodNode getter = method(transformed, "reforging$ingredientFilterConfig", "()Lmezz/jei/common/config/IIngredientFilterConfig;");
        require(count(getter, i -> i instanceof FieldInsnNode f && f.name.equals("config") && f.getOpcode() == GETFIELD) == 1, version + " same instance config");
        analyze(transformed, getter, version + " config accessor");
        rejects(() -> apply(processor, transformed, original), version + " duplicate interface");
        ClassNode missing = node(original); missing.fields.removeIf(f -> f.name.equals("config"));
        rejects(() -> apply(processor, missing, original), version + " missing config field");
        ClassNode collision = node(original); collision.methods.add(new MethodNode(ACC_PUBLIC, "reforging$ingredientFilterConfig", "()V", null, null));
        rejects(() -> apply(processor, collision, original), version + " same-name accessor collision");
        byte[] anvil = find(archive, ViewerCompatProvider.ANVIL); require(anvil != null, version + " original AnvilRecipeCategory");
        ClassNode patchedAnvil = node(anvil); apply(processor, patchedAnvil, anvil);
        analyze(patchedAnvil, method(patchedAnvil, "<init>", "(Lmezz/jei/api/helpers/IGuiHelper;)V"), version + " existing Anvil adaptation");
    }
    public static void main(String[] args) throws Exception {
        Path expectedCandidate = Path.of(args[5]).toRealPath();
        Path loaded = Path.of(CurrencyVisualProvider.class.getProtectionDomain().getCodeSource().getLocation().toURI()).toRealPath();
        require(loaded.equals(expectedCandidate), "providers loaded from exact final candidate");
        currency(Files.readAllBytes(Path.of(args[0])), "Ember 1.2.0");
        currency(Files.readAllBytes(Path.of(args[1])), "Ember 1.3.0");
        viewer(Files.readAllBytes(Path.of(args[2])), "JEI .114");
        viewer(Files.readAllBytes(Path.of(args[3])), "JEI .115");
        var result = new LinkedHashMap<String, Object>();
        result.put("status", "PASS_TARGETED_ORIGINAL_BYTECODE_AND_EXECUTED_WALLET_EXPRESSIONS");
        result.put("checks", checks); result.put("providerArtifact", loaded.toString()); result.put("evidence", evidence);
        result.put("limits", "Actual original-class transformation, emitted-method stack analysis and JVM-executed native wallet expressions; not a full client, renderer or save migration test.");
        Files.writeString(Path.of(args[4]), new GsonBuilder().setPrettyPrinting().create().toJson(result) + "\n");
        System.out.println("PASS " + checks + " targeted checks");
    }
}
