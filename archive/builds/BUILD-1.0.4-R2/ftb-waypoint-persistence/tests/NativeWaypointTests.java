package net.latrox.reforging.ftbwaypoints;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.jar.JarFile;
import net.neoforged.neoforgespi.transformation.*;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import org.objectweb.asm.tree.analysis.*;

/** Executes the actual native shutdown bytecode with an isolated, deferred disk-save fixture.
 * This is not a full Minecraft client test; the live logout/reconnect regression is separate. */
public final class NativeWaypointTests implements Opcodes {
    private static final String TARGET = WaypointPersistenceProvider.TARGET;
    private static final String QUEUE = "dev/ftb/mods/ftbchunks/client/ClientTaskQueue";
    private static final String DIMENSION = "dev/ftb/mods/ftbchunks/client/map/MapDimension";
    private static final String FIXTURE = Type.getInternalName(Lifecycle.class);
    private static final Gson JSON = new GsonBuilder().setPrettyPrinting().create();
    private static final List<String> checks = new ArrayList<>();

    public static void main(String[] args) throws Exception {
        if (args.length < 2) throw new IllegalArgumentException("NativeWaypointTests original-ftb.jar output.json [expected-provider.jar]");
        Path jar = Path.of(args[0]);
        String jarBefore = sha(Files.readAllBytes(jar));
        List<ClassProcessor> processors = new ArrayList<>();
        new WaypointPersistenceProvider().createProcessors(null, processors::add);
        check(processors.size() == 1, "one provider creates one processor");
        ClassProcessor processor = processors.get(0);
        Path providerLocation = Path.of(WaypointPersistenceProvider.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        if (args.length > 2) check(Files.isSameFile(providerLocation, Path.of(args[2])), "provider loaded from final candidate JAR");
        check(processor.handlesClass(new ClassProcessor.SelectionContext(Type.getObjectType(TARGET), false)), "native client target selected");
        check(!processor.handlesClass(new ClassProcessor.SelectionContext(Type.getObjectType(TARGET), true)), "absent optional client target ignored");
        check(!processor.handlesClass(new ClassProcessor.SelectionContext(Type.getObjectType("net/minecraft/server/MinecraftServer"), false)), "server classes ignored");
        check(!processor.handlesClass(new ClassProcessor.SelectionContext(Type.getObjectType(DIMENSION), false)), "unrelated client classes ignored");
        check(processor.runsBefore().contains(ClassProcessorIds.MIXIN), "runs before mixins");

        byte[] original;
        try (JarFile input = new JarFile(jar.toFile())) {
            original = input.getInputStream(input.getJarEntry(TARGET + ".class")).readAllBytes();
            verifyFixturePremises(readClass(input, DIMENSION), readClass(input, QUEUE));
        }
        ClassNode untouched = read(original), fixed = read(original);
        processor.processClass(new ClassProcessor.TransformationContext(Type.getObjectType(TARGET), fixed, false,
                (message, data) -> {}, () -> digest(original)));
        check(!Arrays.equals(bytes(untouched), bytes(fixed)), "actual native class transformed");
        int changedMethods = 0;
        for (int i = 0; i < fixed.methods.size(); i++) {
            MethodNode before = untouched.methods.get(i), after = fixed.methods.get(i);
            if (!Arrays.equals(methodBytes(before), methodBytes(after))) {
                changedMethods++;
                check(after.name.equals("shutdown") && after.desc.equals("()V"), "only shutdown method modified");
            }
            if ((after.access & (ACC_ABSTRACT | ACC_NATIVE)) == 0) new Analyzer<>(new BasicVerifier()).analyze(fixed.name, after);
        }
        check(changedMethods == 1, "one modified native method and all methods pass ASM verifier");
        byte[] once = bytes(fixed);
        check(!WaypointPersistenceProvider.rewrite(fixed) && Arrays.equals(once, bytes(fixed)), "idempotent second rewrite");

        ClassNode upstream = read(once);
        MethodNode shutdown = method(upstream, "shutdown");
        List<MethodInsnNode> flushes = Arrays.stream(shutdown.instructions.toArray())
                .filter(i -> i instanceof MethodInsnNode m && m.owner.equals(QUEUE) && m.name.equals("flushTasks"))
                .map(i -> (MethodInsnNode)i).toList();
        shutdown.instructions.remove(flushes.get(1));
        byte[] safe = bytes(upstream);
        check(!WaypointPersistenceProvider.rewrite(upstream) && Arrays.equals(safe, bytes(upstream)), "upstream reordered safe shutdown accepted unchanged");

        reject(original, n -> n.name = "example/Other", "wrong target rejected atomically");
        reject(original, n -> n.fields.removeIf(f -> f.name.equals("instance")), "missing instance rejected atomically");
        reject(original, n -> n.methods.removeIf(m -> m.name.equals("shutdown")), "missing shutdown rejected atomically");
        reject(original, n -> method(n, "shutdown").access &= ~ACC_STATIC, "instance shutdown rejected atomically");
        reject(original, n -> method(n, "shutdown").instructions.insert(new InsnNode(NOP)), "unknown native body rejected atomically");
        reject(original, n -> { for (AbstractInsnNode i : method(n, "shutdown").instructions) if (i instanceof JumpInsnNode j) { j.setOpcode(IFNONNULL); break; } }, "changed null guard rejected atomically");
        reject(original, n -> { for (AbstractInsnNode i : method(n, "shutdown").instructions) if (i instanceof MethodInsnNode m && m.name.equals("release")) m.name="differentRelease"; }, "changed release capability rejected atomically");

        List<String> oldDisk = List.of("ordinary:QA-Control", "death:Death #2");
        List<String> removed = List.of("ordinary:QA-Control");
        List<String> oldResult = execute(untouched, oldDisk, removed, true);
        check(oldResult.equals(oldDisk), "pre-fix native shutdown reproduces stale death marker on disk");
        check(execute(fixed, oldDisk, removed, true).equals(removed), "fixed native shutdown preserves deletion after delayed writer and disk reload");
        check(Lifecycle.snapshotBeforeRelease && Lifecycle.writerAfterRelease, "live snapshot captured before release; asynchronous disk writer runs after release");
        check(execute(fixed, oldDisk, List.of("ordinary:Renamed", "ordinary:Added"), true)
                .equals(List.of("ordinary:Renamed", "ordinary:Added")), "ordinary renamed and added markers preserved");
        check(execute(fixed, oldDisk, List.of(), true).isEmpty(), "empty waypoint snapshot saved when native loaded regions exist");
        check(execute(upstream, oldDisk, removed, true).equals(removed), "upstream safe ordering retains deletion");
        check(execute(fixed, oldDisk, removed, false).equals(oldDisk) && Lifecycle.events.isEmpty(), "null client map remains no-op");
        check(sha(Files.readAllBytes(jar)).equals(jarBefore), "original third-party JAR unchanged");

        Map<String, Object> report = new LinkedHashMap<>();
        report.put("status", "PASS"); report.put("checks", checks); report.put("checkCount", checks.size());
        report.put("providerLocation", providerLocation.toString());
        report.put("originalJar", jar.toString()); report.put("originalJarSha256", jarBefore);
        report.put("nativeMapManagerClassSha256", sha(original));
        report.put("scope", "Executes the unchanged and transformed native MapManager.shutdown method in isolated JVM classes. A lifecycle fixture verified against native method bytecode defers snapshot writes until after release and reloads a real temporary JSON file. No Minecraft game is launched; live logout/reconnect remains required.");
        Path result = Path.of(args[1]); Files.createDirectories(result.toAbsolutePath().getParent());
        Files.writeString(result, JSON.toJson(report) + "\n");
        System.out.println("PASS " + checks.size() + " checks; native stale snapshot reproduced and corrected");
    }

    private static void verifyFixturePremises(ClassNode dimension, ClassNode queue) {
        MethodNode release = method(dimension, "release");
        boolean nulls = false;
        for (AbstractInsnNode i : release.instructions) if (i instanceof FieldInsnNode f && f.getOpcode() == PUTFIELD && f.name.equals("waypointManager")) {
            AbstractInsnNode previous = i.getPrevious(); while (previous != null && previous.getOpcode() < 0) previous = previous.getPrevious();
            nulls = previous != null && previous.getOpcode() == ACONST_NULL;
        }
        check(nulls, "native release invalidates waypoint manager");
        check(hasCall(method(dimension, "getWaypointManager"), "fromJson"), "native missing manager lazily reloads disk");
        check(hasCall(method(dimension, "saveIfChanged"), "queue"), "native dirty map save is queued");
        MethodNode task = method(dimension, "runMapTask");
        int get = callIndex(task, "getWaypointManager"), copy = callIndex(task, "copyOf"), execute = callIndex(task, "execute");
        check(get >= 0 && copy > get && execute > copy, "native task copies live waypoint collection before executor submission");
        check(hasCall(method(queue, "flushTasks"), "pollFirst") && hasCall(method(queue, "flushTasks"), "tryRunTask")
                && hasCall(method(queue, "tryRunTask"), "runMapTask"), "native queue flush executes map tasks synchronously");
        for (String name : List.of("flushTasks", "tryRunTask")) {
            MethodNode method = method(queue, name);
            check((method.access & ACC_SYNCHRONIZED) == 0 && Arrays.stream(method.instructions.toArray())
                    .noneMatch(i -> i.getOpcode() == MONITORENTER || i instanceof MethodInsnNode m
                            && Set.of("join", "wait", "await", "get").contains(m.name)), "native " + name + " has no lock or blocking executor wait");
        }
    }

    public static final class Lifecycle {
        static Path disk;
        static List<String> live;
        static final List<List<String>> pendingWrites = new ArrayList<>();
        static final List<String> events = new ArrayList<>();
        static boolean dirty, queued, released, snapshotBeforeRelease, writerAfterRelease;
        public static void save() { events.add("queue-save"); if (dirty) { queued = true; dirty = false; } }
        public static void release() { events.add("release"); released = true; live = null; }
        public static void clear() { events.add("clear-current"); }
        public static void flush() {
            events.add("flush");
            if (queued) {
                queued = false;
                if (live == null) live = readDisk();
                List<String> immutableSnapshot = List.copyOf(live);
                snapshotBeforeRelease = !released;
                // Native runMapTask schedules its immutable waypoint snapshot on MAP_EXECUTOR.
                // The fixture always has loaded map regions, so an empty waypoint list is saved too.
                pendingWrites.add(immutableSnapshot);
            }
        }
        static List<String> readDisk() {
            try { String[] values = JSON.fromJson(Files.readString(disk), String[].class); return new ArrayList<>(Arrays.asList(values)); }
            catch (Exception ex) { throw new RuntimeException(ex); }
        }
    }

    private static List<String> execute(ClassNode nativeClass, List<String> oldDisk, List<String> live, boolean instance) throws Exception {
        Lifecycle.disk = Files.createTempFile("reforging-ftb-waypoints-", ".json");
        try {
            Files.writeString(Lifecycle.disk, JSON.toJson(oldDisk));
            Lifecycle.live = new ArrayList<>(live); Lifecycle.pendingWrites.clear(); Lifecycle.events.clear();
            Lifecycle.dirty = true; Lifecycle.queued = false; Lifecycle.released = false;
            Lifecycle.snapshotBeforeRelease = false; Lifecycle.writerAfterRelease = false;
            Map<String, byte[]> classes = new HashMap<>();
            ClassNode manager = skeleton(TARGET);
            manager.fields.add(new FieldNode(ACC_PUBLIC | ACC_STATIC, "instance", "L"+TARGET+";", null, null));
            MethodNode nativeShutdown = method(nativeClass, "shutdown");
            MethodNode copied = new MethodNode(nativeShutdown.access, nativeShutdown.name,
                    nativeShutdown.desc, nativeShutdown.signature, nativeShutdown.exceptions.toArray(String[]::new));
            nativeShutdown.accept(copied);
            manager.methods.add(copied);
            manager.methods.add(delegate("saveAllRegions", "save", false));
            manager.methods.add(delegate("release", "release", false));
            classes.put(TARGET.replace('/', '.'), computedBytes(manager));
            ClassNode queue = skeleton(QUEUE); queue.methods.add(delegate("flushTasks", "flush", true));
            classes.put(QUEUE.replace('/', '.'), computedBytes(queue));
            ClassNode dimension = skeleton(DIMENSION); dimension.methods.add(delegate("clearCurrentDimension", "clear", true));
            classes.put(DIMENSION.replace('/', '.'), computedBytes(dimension));
            ClassLoader loader = new ClassLoader(NativeWaypointTests.class.getClassLoader()) {
                @Override protected Class<?> findClass(String name) throws ClassNotFoundException {
                    byte[] data = classes.get(name); if (data == null) throw new ClassNotFoundException(name);
                    return defineClass(name, data, 0, data.length);
                }
            };
            Class<?> target = loader.loadClass(TARGET.replace('/', '.'));
            if (instance) target.getField("instance").set(null, target.getConstructor().newInstance());
            target.getMethod("shutdown").invoke(null);
            // Deliberately delay disk writes until after native shutdown/release has completed.
            for (List<String> snapshot : Lifecycle.pendingWrites) {
                Lifecycle.writerAfterRelease = Lifecycle.released;
                Files.writeString(Lifecycle.disk, JSON.toJson(snapshot));
            }
            return Lifecycle.readDisk();
        } finally { Files.deleteIfExists(Lifecycle.disk); }
    }

    private static ClassNode skeleton(String name) {
        ClassNode node = new ClassNode(); node.version = V25; node.access = ACC_PUBLIC; node.name = name; node.superName = "java/lang/Object";
        MethodNode constructor = new MethodNode(ACC_PUBLIC, "<init>", "()V", null, null);
        constructor.instructions.add(new VarInsnNode(ALOAD, 0));
        constructor.instructions.add(new MethodInsnNode(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false));
        constructor.instructions.add(new InsnNode(RETURN)); node.methods.add(constructor); return node;
    }
    private static MethodNode delegate(String name, String target, boolean isStatic) {
        MethodNode method = new MethodNode(ACC_PUBLIC | (isStatic ? ACC_STATIC : 0), name, "()V", null, null);
        method.instructions.add(new MethodInsnNode(INVOKESTATIC, FIXTURE, target, "()V", false));
        method.instructions.add(new InsnNode(RETURN)); return method;
    }
    private static void reject(byte[] original, java.util.function.Consumer<ClassNode> mutation, String name) {
        ClassNode node = read(original); mutation.accept(node); byte[] before = bytes(node);
        boolean rejected = false; try { WaypointPersistenceProvider.rewrite(node); } catch (IllegalStateException expected) { rejected = true; }
        check(rejected && Arrays.equals(before, bytes(node)), name);
    }
    private static int callIndex(MethodNode method, String name) {
        int i = 0; for (AbstractInsnNode insn : method.instructions) { if (insn instanceof MethodInsnNode call && call.name.equals(name)) return i; i++; } return -1;
    }
    private static boolean hasCall(MethodNode method, String name) { return callIndex(method, name) >= 0; }
    private static MethodNode method(ClassNode node, String name) { return node.methods.stream().filter(m -> m.name.equals(name)).findFirst().orElseThrow(); }
    private static ClassNode readClass(JarFile jar, String name) throws Exception { return read(jar.getInputStream(jar.getJarEntry(name+".class")).readAllBytes()); }
    private static ClassNode read(byte[] data) { ClassNode node = new ClassNode(); new ClassReader(data).accept(node, 0); return node; }
    private static byte[] bytes(ClassNode node) { ClassWriter writer = new ClassWriter(0); node.accept(writer); return writer.toByteArray(); }
    private static byte[] computedBytes(ClassNode node) { ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS); node.accept(writer); return writer.toByteArray(); }
    private static byte[] methodBytes(MethodNode method) { ClassNode node = skeleton(TARGET); node.methods.clear(); node.methods.add(method); return bytes(node); }
    private static void check(boolean success, String name) { if (!success) throw new AssertionError(name); checks.add(name); }
    private static byte[] digest(byte[] data) { try { return MessageDigest.getInstance("SHA-256").digest(data); } catch (Exception ex) { throw new RuntimeException(ex); } }
    private static String sha(byte[] data) { return HexFormat.of().formatHex(digest(data)); }
}
