import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.InvocationTargetException;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.function.Consumer;
import java.util.zip.*;
import org.objectweb.asm.*;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.SimpleRemapper;
import org.objectweb.asm.tree.*;
import org.objectweb.asm.tree.analysis.*;
import net.neoforged.neoforgespi.transformation.ClassProcessor;
import net.neoforged.neoforge.transfer.transaction.*;
import net.latrox.reforging.heat.HeatEnergyRemainderProvider;
import mekanism.api.AutomationType;
import mekanism.api.transaction.*;
import mekanism.common.capabilities.energy.BasicEnergyContainer;
import mekanism.common.lib.transaction.SimpleDoubleJournal;
import com.google.gson.GsonBuilder;

/** Executes the actual injected bytecode with native energy containers and journals.
 * Only the surrounding world/tile receiver is replaced for this no-game test.
 */
public final class HeatEnergyTest implements Opcodes {
    static int checks;
    static final List<String> evidence = new ArrayList<>();
    static Method insert;
    static Field carry;
    static Class<?> fixture;
    static void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
        checks++; evidence.add(label);
    }
    static void near(double actual, double expected, String label) {
        check(Math.abs(actual - expected) < 1e-8, label + " [" + actual + "]");
    }
    static byte[] read(String jar, String name) throws Exception {
        try (var z = new ZipFile(jar)) { return z.getInputStream(z.getEntry(name + ".class")).readAllBytes(); }
    }
    static byte[] digest(byte[] raw) throws Exception { return MessageDigest.getInstance("SHA-256").digest(raw); }
    static String sha(byte[] raw) throws Exception { return HexFormat.of().formatHex(digest(raw)); }
    static ClassNode node(byte[] raw) { var n = new ClassNode(); new ClassReader(raw).accept(n, 0); return n; }
    static byte[] bytes(ClassNode n) { var w = new ClassWriter(ClassWriter.COMPUTE_MAXS); n.accept(w); return w.toByteArray(); }
    static MethodNode simulate(ClassNode n) { return n.methods.stream().filter(m -> m.name.equals("simulate") && m.desc.equals(HeatEnergyRemainderProvider.SIMULATE)).findFirst().orElseThrow(); }
    static MethodInsnNode call(ClassNode n, String name) {
        for (var i : simulate(n).instructions) if (i instanceof MethodInsnNode c && c.name.equals(name)) return c;
        throw new AssertionError("Missing call " + name);
    }
    static ClassProcessor.ComputeFlags apply(ClassNode n, byte[] hash, List<String> audit) {
        return new HeatEnergyRemainderProvider.Processor().processClass(new ClassProcessor.TransformationContext(
            Type.getObjectType(n.name), n, false, (message, args) -> audit.add(message), () -> hash));
    }
    static void rejects(byte[] raw, byte[] hash, Consumer<ClassNode> mutate, String label) {
        ClassNode n = node(raw); mutate.accept(n); byte[] before = bytes(n); var audit = new ArrayList<String>();
        try { apply(n, hash, audit); }
        catch (IllegalStateException expected) {
            check(Arrays.equals(before, bytes(n)) && audit.isEmpty(), label + "; no mutation/success audit"); return;
        }
        throw new AssertionError("Accepted " + label);
    }
    public static final class ServerWorld {}
    public static class Base {
        public Object world = new ServerWorld();
        public BasicEnergyContainer energy;
        public Object getLevel() { return world; }
        public BasicEnergyContainer energyContainer() { return energy; }
    }
    public static class LimitedEnergy extends BasicEnergyContainer {
        LimitedEnergy(long size, RateLimitTracker limiter) { super(size, x -> true, x -> true, limiter, null, null); }
    }
    static final class Loader extends ClassLoader {
        Loader() { super(HeatEnergyTest.class.getClassLoader()); }
        Class<?> define(byte[] raw) { return defineClass(null, raw, 0, raw.length); }
    }
    static void makeFixture(ClassNode transformed, Path output) throws Exception {
        var selected = new ClassNode(); selected.version = V25; selected.access = ACC_PUBLIC;
        selected.name = HeatEnergyRemainderProvider.TARGET;
        selected.superName = "HeatEnergyTest$Base";
        selected.fields.addAll(transformed.fields.stream().filter(f -> f.name.startsWith("reforging$heat")).toList());
        selected.methods.addAll(transformed.methods.stream().filter(m -> m.name.startsWith("reforging$")).toList());
        var ctor = new MethodNode(ACC_PUBLIC, "<init>", "()V", null, null);
        ctor.instructions.add(new VarInsnNode(ALOAD, 0));
        ctor.instructions.add(new MethodInsnNode(INVOKESPECIAL, selected.superName, "<init>", "()V", false));
        ctor.instructions.add(new InsnNode(RETURN)); selected.methods.add(ctor);
        var mapping = Map.of(HeatEnergyRemainderProvider.TARGET, "HeatFixture",
            "net/minecraft/server/level/ServerLevel", "HeatEnergyTest$ServerWorld",
            "net/minecraft/world/level/Level", "java/lang/Object");
        var remapped = new ClassNode(); selected.accept(new ClassRemapper(remapped, new SimpleRemapper(mapping)));
        var w = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS); remapped.accept(w);
        byte[] emitted = w.toByteArray(); Files.write(output, emitted); fixture = new Loader().define(emitted);
        insert = fixture.getDeclaredMethod(HeatEnergyRemainderProvider.HELPER, double.class, int.class, TransactionContext.class); insert.setAccessible(true);
        carry = fixture.getDeclaredField("reforging$heatEnergyRemainder"); carry.setAccessible(true);
        check(selected.fields.size() == 1 && selected.methods.size() == 3, "Fixture executes exactly the two production helper methods and transient journal field");
    }
    static Base tile(long size) throws Exception { return tile(BasicEnergyContainer.create(size, null)); }
    static Base tile(BasicEnergyContainer energy) throws Exception { Base t = (Base) fixture.getConstructor().newInstance(); t.energy = energy; return t; }
    static double remainder(Base t) throws Exception { var journal = (SimpleDoubleJournal) carry.get(t); return journal == null ? 0 : journal.value; }
    static void invoke(Base t, double raw, int cap, TransactionContext tx) throws Exception {
        try { insert.invoke(t, raw, cap, tx); }
        catch (InvocationTargetException e) { if(e.getCause() instanceof Exception x) throw x; throw e; }
    }
    static void tick(Base t, double raw, int cap) throws Exception { try(var tx = Transaction.openRoot()) { invoke(t, raw, cap, tx); tx.commit(); } }
    static void execution() throws Exception {
        Base a = tile(10000);
        try (var tx = Transaction.openRoot()) {
            int accepted = a.energy.insert(7, tx, AutomationType.INTERNAL);
            check(accepted == 7 && a.energy.getAmountAsLong() == 7, "Native BasicEnergyContainer.insert returns accepted energy");
        }
        check(a.energy.getAmountAsLong() == 0, "Native energy journal abort restores storage");
        for (int i = 0; i < 100; i++) tick(a, .305, 208);
        check(a.energy.getAmountAsLong() == 30, "Sub-one-FE output accumulates over 100 committed ticks");
        near(remainder(a), .5, "Sub-one-FE carry remains bounded");
        for (int i = 0; i < 100; i++) tick(a, 1.169684, 208);
        check(a.energy.getAmountAsLong() == 147, "One passive lava contact retains fractional output");
        near(remainder(a), .4684, "Native output plus carry conserves uncapped thermal energy");
        long before = a.energy.getAmountAsLong(); double previous = remainder(a);
        try (var tx = Transaction.openRoot()) { invoke(a, 12.75, 208, tx); }
        check(a.energy.getAmountAsLong() == before, "Aborted root reverses real energy insertion");
        near(remainder(a), previous, "Aborted root reverses fractional carry");
        try (var root = Transaction.openRoot()) {
            invoke(a, .2, 208, root);
            try (var nested = Transaction.open(root)) { invoke(a, 20.8, 208, nested); }
            check(a.energy.getAmountAsLong() == before, "Aborted child restores only child energy");
            near(remainder(a), previous + .2, "Aborted child preserves parent's carry");
            root.commit();
        }
        previous = remainder(a);
        try (var root = Transaction.openRoot()) {
            try (var nested = Transaction.open(root)) { invoke(a, 20.8, 208, nested); nested.commit(); }
        }
        check(a.energy.getAmountAsLong() == before, "Committed child is reverted by parent abort");
        near(remainder(a), previous, "Committed child carry is reverted by parent abort");
        try (var root = Transaction.openRoot()) {
            try (var nested = Transaction.open(root)) { invoke(a, 20.8, 208, nested); nested.commit(); }
            root.commit();
        }
        check(a.energy.getAmountAsLong() == before + 21, "Nested and root commit retain actual insertion");
        near(remainder(a), previous + 20.8 - 21, "Nested and root commit retain carry");
        Base capped = tile(Long.MAX_VALUE); tick(capped, .75, 1);
        for (int i = 0; i < 3; i++) tick(capped, 1000000.25, 1);
        check(capped.energy.getAmountAsLong() == 3, "Per-tick native cap is never exceeded"); near(remainder(capped), .75, "Excess generated energy is discarded before accumulation");
        tick(capped, .25, 1); check(capped.energy.getAmountAsLong() == 4, "Prior sub-FE carry survives capped ticks"); near(remainder(capped), 0, "No capped excess is banked");
        tick(capped, Double.MAX_VALUE, Integer.MAX_VALUE);
        check(capped.energy.getAmountAsLong() == 4L + Integer.MAX_VALUE, "Huge finite heat respects integer output cap without overflow");
        Base partial = tile(2); tick(partial, .75, 208); tick(partial, 3.5, 208);
        check(partial.energy.getAmountAsLong() == 2, "Partial insertion saturates native capacity"); near(remainder(partial), 0, "Partial insertion clears carry");
        tick(partial, .9, 208); near(remainder(partial), 0, "Full container cannot charge fractional buffer");
        partial.energy.setEnergy(0, null); tick(partial, .2, 208); near(remainder(partial), .2, "Draining full storage reveals no hidden energy");
        Base exact = tile(1); tick(exact, .75, 208); tick(exact, .75, 208);
        check(exact.energy.getAmountAsLong() == 1, "Exact capacity fill inserts available integer"); near(remainder(exact), 0, "Exact full buffer discards fractional residue");
        long[] clock = {1}; var limiter = ITransactionHelper.INSTANCE.createRateLimitTracker(() -> clock[0], () -> 1);
        Base limited = tile(new LimitedEnergy(100, limiter)); tick(limited, .75, 208); tick(limited, 3, 208);
        check(limited.energy.getAmountAsLong() == 1, "Native rate limiter caps accepted energy"); near(remainder(limited), 0, "Rate-limited partial insertion clears carry");
        tick(limited, 1.5, 208); check(limited.energy.getAmountAsLong() == 1, "Exhausted native rate limiter rejects additional insertion"); near(remainder(limited), 0, "Rejected insertion cannot bank energy");
        clock[0]++; try (var tx = Transaction.openRoot()) { invoke(limited, 1.25, 208, tx); }
        check(limited.energy.getAmountAsLong() == 1, "Aborted rate-limited insertion restores energy"); near(remainder(limited), 0, "Aborted rate-limited insertion restores carry");
        tick(limited, 1.25, 208); check(limited.energy.getAmountAsLong() == 2, "Aborted native rate use is available to next transaction"); near(remainder(limited), .25, "Fully accepted rate-limited insertion retains bounded carry");
        Base denied = tile(BasicEnergyContainer.create(100, x -> true, x -> false, null)); tick(denied, 4.75, 208);
        check(denied.energy.getAmountAsLong() == 0, "Native insertion policy is respected"); near(remainder(denied), 0, "Rejected native insertion clears carry");
        for (double invalid : new double[]{Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, 0, -1}) {
            Base invalidTile = tile(100); tick(invalidTile, .75, 208); tick(invalidTile, invalid, 208);
            check(invalidTile.energy.getAmountAsLong() == 0 && remainder(invalidTile) == 0, "Invalid/nonpositive heat clears carry: " + invalid);
        }
        for (int cap : new int[]{0, -1}) { Base t = tile(100); tick(t, .75, 208); tick(t, 4.5, cap); check(t.energy.getAmountAsLong() == 0 && remainder(t) == 0, "Nonpositive cap cannot create energy: " + cap); }
        Base cleared = tile(100); tick(cleared, .75, 208);
        try (var tx = Transaction.openRoot()) { invoke(cleared, Double.NaN, 208, tx); near(remainder(cleared), 0, "Invalid heat clears carry inside transaction"); }
        near(remainder(cleared), .75, "Aborting carry clear restores its prior value");
        for (double bad : new double[]{Double.NaN, Double.POSITIVE_INFINITY, -.1, 1, 100}) {
            ((SimpleDoubleJournal) carry.get(cleared)).value = bad; tick(cleared, .25, 208);
            near(remainder(cleared), .25, "Invalid previous journal value cannot mint energy: " + bad);
        }
        Base other = tile(100); tick(other, .1, 208); near(remainder(cleared), .25, "Generator carries are per-instance"); near(remainder(other), .1, "Second generator has its own carry");
        Base guarded = tile(100); guarded.world = new Object(); tick(guarded, 100, 208);
        check(guarded.energy.getAmountAsLong() == 0 && carry.get(guarded) == null, "Non-server world cannot initialize or generate energy");
        guarded.world = null; tick(guarded, 100, 208); check(carry.get(guarded) == null, "Uninitialized world cannot initialize carry");
        guarded.world = new ServerWorld(); invoke(guarded, 100, 208, null); check(guarded.energy.getAmountAsLong() == 0 && carry.get(guarded) == null, "Missing transaction cannot generate or initialize carry");
        check(Modifier.isTransient(carry.getModifiers()) && !Modifier.isStatic(carry.getModifiers()), "Carry is transient and never a shared/persisted output buffer");
    }
    static void prepareServiceBootstrap(String core, Path out) throws Exception {
        // MekanismAPI's unrelated registry initializer requires a running FML game.
        // Retain the actual service lookup method; limit this test-only class to
        // its two fields. No energy/transaction class or method is replaced.
        ClassNode nativeApi = node(read(core, "mekanism/api/MekanismAPI")), shim = new ClassNode();
        shim.version = nativeApi.version; shim.access = ACC_PUBLIC; shim.name = nativeApi.name; shim.superName = "java/lang/Object";
        shim.fields.addAll(nativeApi.fields.stream().filter(f -> f.name.equals("SERVICE_CL") || f.name.equals("logger")).toList());
        shim.methods.addAll(nativeApi.methods.stream().filter(m -> m.name.equals("getService")).toList());
        if (shim.fields.size() != 2 || shim.methods.size() != 1) throw new AssertionError("Changed native service bootstrap");
        var init = new MethodNode(ACC_STATIC, "<clinit>", "()V", null, null);
        init.instructions.add(new LdcInsnNode(Type.getObjectType(shim.name)));
        init.instructions.add(new MethodInsnNode(INVOKEVIRTUAL, "java/lang/Class", "getClassLoader", "()Ljava/lang/ClassLoader;", false));
        init.instructions.add(new FieldInsnNode(PUTSTATIC, shim.name, "SERVICE_CL", "Ljava/lang/ClassLoader;"));
        init.instructions.add(new LdcInsnNode("HeatEnergyTest"));
        init.instructions.add(new MethodInsnNode(INVOKESTATIC, "org/slf4j/LoggerFactory", "getLogger", "(Ljava/lang/String;)Lorg/slf4j/Logger;", false));
        init.instructions.add(new FieldInsnNode(PUTSTATIC, shim.name, "logger", "Lorg/slf4j/Logger;"));
        init.instructions.add(new InsnNode(RETURN)); shim.methods.add(init);
        Path file = out.resolve(shim.name + ".class"); Files.createDirectories(file.getParent()); Files.write(file, bytes(shim));
    }
    public static void main(String[] args) throws Exception {
        if (args[0].equals("--prepare-service-bootstrap")) { prepareServiceBootstrap(args[1], Path.of(args[2])); return; }
        Path out = Path.of(args[2]); Files.createDirectories(out);
        var processor = new HeatEnergyRemainderProvider.Processor();
        for (var entry : HeatEnergyRemainderProvider.HASHES.entrySet()) {
            byte[] raw = read(entry.getKey().equals(HeatEnergyRemainderProvider.TARGET) ? args[1] : args[0], entry.getKey());
            check(sha(raw).equals(entry.getValue()), "Actual native input hash: " + entry.getKey());
            check(processor.handlesClass(new ClassProcessor.SelectionContext(Type.getObjectType(entry.getKey()), false)), "Provider selects guarded native class " + entry.getKey());
            check(!processor.handlesClass(new ClassProcessor.SelectionContext(Type.getObjectType(entry.getKey()), true)), "Provider ignores empty " + entry.getKey());
            if (!entry.getKey().equals(HeatEnergyRemainderProvider.TARGET)) {
                ClassNode n = node(raw); byte[] before = bytes(n);
                check(apply(n, digest(raw), new ArrayList<>()) == ClassProcessor.ComputeFlags.NO_REWRITE && Arrays.equals(before, bytes(n)), "Guard-only native dependency stays unchanged " + entry.getKey());
            }
        }
        check(!processor.handlesClass(new ClassProcessor.SelectionContext(Type.getObjectType("unrelated/Class"), false)), "Unrelated classes ignored");
        byte[] raw = read(args[1], HeatEnergyRemainderProvider.TARGET); byte[] hash = digest(raw);
        ClassNode original = node(raw), transformed = node(raw); var audit = new ArrayList<String>();
        check(apply(transformed, hash, audit) == ClassProcessor.ComputeFlags.COMPUTE_FRAMES, "Production transformer requests frame recomputation");
        check(audit.size() == 1, "Exactly one successful transformation audit");
        check(call(transformed, HeatEnergyRemainderProvider.HELPER).desc.equals(HeatEnergyRemainderProvider.HELPER_DESC), "Actual simulate invokes generated helper with double, cap and native transaction");
        check(transformed.fields.size() == original.fields.size() + 1 && transformed.methods.size() == original.methods.size() + 2, "Only bounded carry and two helpers added");
        for (var m : transformed.methods) if ((m.access & (ACC_ABSTRACT | ACC_NATIVE)) == 0) new Analyzer<>(new BasicVerifier()).analyze(transformed.name, m);
        check(true, "ASM verifier accepts every method of actual transformed native class");
        Files.write(out.resolve("TileEntityHeatGenerator-transformed.class"), bytes(transformed));
        makeFixture(transformed, out.resolve("HeatFixture.class")); execution();
        transformed.methods.set(transformed.methods.indexOf(simulate(transformed)), simulate(original));
        transformed.fields.removeIf(f -> f.name.startsWith("reforging$heat")); transformed.methods.removeIf(m -> m.name.startsWith("reforging$"));
        check(Arrays.equals(bytes(original), bytes(transformed)), "Every original field and unrelated method remains byte-identical");
        byte[] wrong = hash.clone(); wrong[0] ^= 1;
        rejects(raw, wrong, n -> {}, "Changed native hash rejected");
        rejects(raw, hash, n -> n.superName = "wrong/Parent", "Changed hierarchy rejected");
        rejects(raw, hash, n -> n.methods.remove(simulate(n)), "Missing simulate rejected");
        rejects(raw, hash, n -> n.methods.add(simulate(n)), "Duplicate simulate rejected");
        rejects(raw, hash, n -> simulate(n).access = ACC_PUBLIC | ACC_STATIC, "Static simulate rejected");
        rejects(raw, hash, n -> call(n, "insert").owner = "wrong/Energy", "Foreign insertion owner rejected");
        rejects(raw, hash, n -> call(n, "insert").desc = "()I", "Changed native insertion API rejected");
        rejects(raw, hash, n -> call(n, "clampToInt").setOpcode(INVOKEVIRTUAL), "Changed clamp invocation rejected");
        rejects(raw, hash, n -> simulate(n).instructions.remove(call(n, "insert")), "Missing insertion rejected");
        rejects(raw, hash, n -> simulate(n).instructions.insertBefore(call(n, "insert"), new InsnNode(NOP)), "Changed insertion shape rejected");
        rejects(raw, hash, n -> n.fields.add(new FieldNode(ACC_PRIVATE, "reforging$heatCollision", "D", null, null)), "Conflicting carry field rejected");
        rejects(raw, hash, n -> HeatEnergyRemainderProvider.rewrite(n), "Second transformation rejected");
        var report = new LinkedHashMap<String,Object>(); report.put("status", "PASS"); report.put("checks", checks); report.put("evidence", evidence);
        report.put("nativeClasses", HeatEnergyRemainderProvider.HASHES);
        report.put("scope", "Actual guarded Heat Generator transformation and compiled injected helper bytecode. Real Mekanism BasicEnergyContainer, SimpleDoubleJournal, rate limiter and NeoForge root/nested transactions. Surrounding receiver/world types are replaced; a test-only MekanismAPI bootstrap retains native service lookup but omits unrelated game registries. No energy/transaction class is replaced. Full tile/server thermal gameplay remains a separate native integration check.");
        Files.writeString(out.resolve("heat-verification.json"), new GsonBuilder().setPrettyPrinting().create().toJson(report));
        System.out.println("PASS " + checks + " heat transformation/native journal checks");
    }
}
