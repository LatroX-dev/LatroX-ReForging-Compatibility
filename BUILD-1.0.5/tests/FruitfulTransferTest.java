import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.zip.ZipFile;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import org.objectweb.asm.tree.analysis.*;
import org.spongepowered.asm.launch.MixinBootstrap;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.service.MixinService;
import com.llamalad7.mixinextras.MixinExtrasBootstrap;
import net.latrox.reforging.fruitfulearly.FruitfulProvider;

/** Actual upstream MixinExtras transformation; no mod or launcher installation. */
public final class FruitfulTransferTest {
    static int checks;
    static void check(boolean value, String message) { checks++; if (!value) throw new AssertionError(message); }
    static byte[] read(Path archive, String name) throws Exception {
        try (var z = new ZipFile(archive.toFile())) { return z.getInputStream(z.getEntry(name + ".class")).readAllBytes(); }
    }
    static ClassNode node(byte[] bytes) { var n = new ClassNode(); new ClassReader(bytes).accept(n, 0); return n; }
    static byte[] bytes(ClassNode node) { var w = new ClassWriter(ClassWriter.COMPUTE_MAXS); node.accept(w); return w.toByteArray(); }
    static void rejected(Runnable action, String expected) {
        try { action.run(); throw new AssertionError("Changed contract accepted: " + expected); }
        catch (IllegalStateException ex) { check(ex.getMessage().contains(expected), "Specific guard rejected: " + ex); }
    }
    static MethodNode wrapper(ClassNode n) { return n.methods.stream().filter(m -> m.name.startsWith("fruits$useVanillaBrewingStandMenuType")).findFirst().orElseThrow(); }
    static void guardChecks(byte[] mixin, byte[] jei) throws Exception {
        FruitfulProvider.verifyTransfer(MessageDigest.getInstance("SHA-256").digest(mixin)); checks++;
        var altered = mixin.clone(); altered[altered.length - 1] ^= 1;
        byte[] alteredHash = MessageDigest.getInstance("SHA-256").digest(altered);
        rejected(() -> FruitfulProvider.verifyTransfer(alteredHash), "upstream review");
        var changedJei = jei.clone(); changedJei[changedJei.length - 1] ^= 1;
        rejected(() -> FruitfulProvider.rewriteTransfer(node(mixin), changedJei), "upstream review");
        var missing = node(mixin); missing.methods.remove(wrapper(missing));
        rejected(() -> FruitfulProvider.rewriteTransfer(missing, jei), "one original");
        var shape = node(mixin); wrapper(shape).desc = "()V";
        rejected(() -> FruitfulProvider.rewriteTransfer(shape, jei), "wrapper shape");
        var selector = node(mixin); wrapper(selector).visibleAnnotations.getFirst().values = new ArrayList<>(List.of("method", List.of("other")));
        rejected(() -> FruitfulProvider.rewriteTransfer(selector, jei), "selector");
        var twice = node(mixin); check(FruitfulProvider.rewriteTransfer(twice, jei), "Current target rewritten");
        rejected(() -> FruitfulProvider.rewriteTransfer(twice, jei), "wrapper shape");
        var p = new FruitfulProvider.Processor();
        var wrong = node(mixin);
        var context = new net.neoforged.neoforgespi.transformation.ClassProcessor.TransformationContext(
            Type.getObjectType(wrong.name), wrong, false, (message, args) -> {}, () -> alteredHash);
        rejected(() -> p.processClass(context), "upstream review");
    }
    public static Object extract(Object value) {
        if (value instanceof UnsupportedOperationException exception) throw exception;
        return value;
    }
    /** Execute the two emitted methods, substituting only external registry/menu access.
     * The transformed branches, injection calls, exception handling and identities are retained. */
    static void execute(ClassNode transformed, MethodNode hook, MethodNode lookup) throws Exception {
        String owner = "FruitfulTransferProbe";
        var probe = new ClassNode(); probe.version = Opcodes.V25; probe.access = Opcodes.ACC_PUBLIC;
        probe.name = owner; probe.superName = "java/lang/Object";
        probe.fields.add(new FieldNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "brewer", "Ljava/lang/Object;", null, null));
        probe.fields.add(new FieldNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "vanilla", "Ljava/lang/Object;", null, null));
        for (var input : List.of(hook, lookup)) {
            var method = new MethodNode(); input.accept(method);
            method.name = input.name;
            method.access = Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC; method.desc = "(Ljava/lang/Object;)Ljava/lang/Object;";
            method.signature = null; method.visibleAnnotations = null; method.invisibleAnnotations = null;
            method.localVariables = null;
            for (var instruction : method.instructions.toArray()) {
                if (instruction instanceof FrameNode) method.instructions.remove(instruction);
                else if (instruction instanceof FieldInsnNode field) {
                    check(field.name.equals("BREWER_MENU") || field.name.equals("BREWING_STAND"), "Only reviewed external fields");
                    field.owner = owner; field.name = field.name.equals("BREWER_MENU") ? "brewer" : "vanilla"; field.desc = "Ljava/lang/Object;";
                } else if (instruction instanceof MethodInsnNode call) {
                    if (call.owner.equals("snownee/kiwi/KiwiGO") && call.name.equals("getOrCreate")) method.instructions.remove(call);
                    else if (call.owner.equals("net/minecraft/world/inventory/AbstractContainerMenu") && call.name.equals("getType")) {
                        call.setOpcode(Opcodes.INVOKESTATIC); call.owner = "FruitfulTransferTest"; call.name = "extract"; call.desc = "(Ljava/lang/Object;)Ljava/lang/Object;";
                    } else if (call.owner.equals(transformed.name) && call.name.equals(hook.name)) {
                        call.owner = owner; call.desc = "(Ljava/lang/Object;)Ljava/lang/Object;";
                    } else throw new AssertionError("Unexpected generated call " + call.owner + "." + call.name);
                }
            }
            probe.methods.add(method);
        }
        var writer = new ClassWriter(ClassWriter.COMPUTE_FRAMES); probe.accept(writer);
        class Loader extends ClassLoader { Class<?> define(byte[] data) { return defineClass(null, data, 0, data.length); } }
        var type = new Loader().define(writer.toByteArray());
        Object brewer = new Object(), vanilla = new Object(), other = new Object();
        type.getField("brewer").set(null, brewer); type.getField("vanilla").set(null, vanilla);
        var method = type.getMethod(lookup.name, Object.class);
        check(method.invoke(null, brewer) == vanilla, "Custom brewer normalizes to vanilla menu type");
        check(method.invoke(null, vanilla) == vanilla, "Vanilla menu identity retained");
        check(method.invoke(null, other) == other, "Foreign menu identity retained");
        check(method.invoke(null, new Object[]{null}) == null, "Null lookup retained");
        check(method.invoke(null, new UnsupportedOperationException()) == null, "Original unsupported-menu fallback retained");
    }
    public static void main(String[] args) throws Exception {
        String mode = args[0]; Path originalFruitful = Path.of(args[1]), originalJei = Path.of(args[2]);
        Path resources = Path.of(args[3]), evidence = Path.of(args[4]);
        check(Path.of(FruitfulProvider.class.getProtectionDomain().getCodeSource().getLocation().toURI()).equals(Path.of(args[5])), "Provider loaded from candidate archive");
        byte[] mixin = read(originalFruitful, FruitfulProvider.TRANSFER), target = read(originalJei, FruitfulProvider.JEI_TRANSFER);
        FruitfulProvider.verifyTransfer(MessageDigest.getInstance("SHA-256").digest(mixin)); checks++;
        var adapted = node(mixin);
        if (mode.equals("patched115")) {
            guardChecks(mixin, target);
            check(FruitfulProvider.rewriteTransfer(adapted, target), "115 adapter selected");
            var hook = wrapper(adapted);
            new Analyzer<BasicValue>(new BasicVerifier()).analyze(adapted.name, hook); checks++;
            mixin = bytes(adapted);
        } else if (mode.startsWith("legacy")) {
            byte[] before = bytes(adapted);
            check(!FruitfulProvider.rewriteTransfer(adapted, target), "Legacy wrapper left intact");
            check(Arrays.equals(before, bytes(adapted)), "Legacy in-memory bytecode completely unchanged");
        } else check(mode.equals("raw115"), "Known mode");
        Path mixinFile = resources.resolve(FruitfulProvider.TRANSFER + ".class"); Files.createDirectories(mixinFile.getParent()); Files.write(mixinFile, mixin);
        Files.writeString(resources.resolve("fruitful_transfer_test.mixins.json"), "{\"required\":true,\"package\":\"snownee.fruits.mixin.jei\",\"compatibilityLevel\":\"JAVA_25\",\"client\":[\"RecipeTransferManagerMixin\"],\"injectors\":{\"defaultRequire\":1}}");
        System.setProperty("mixin.debug.countInjections", "true");
        MixinBootstrap.init();
        MixinEnvironment.getDefaultEnvironment().setSide(MixinEnvironment.Side.CLIENT);
        Mixins.addConfiguration("fruitful_transfer_test.mixins.json");
        var service = (NativeMixinService)MixinService.getService();
        var transformer = service.factory().createTransformer();
        MixinEnvironment.getDefaultEnvironment().setActiveTransformer(transformer);
        MixinExtrasBootstrap.init();
        byte[] after = null;
        try { after = transformer.transformClassBytes(FruitfulProvider.JEI_TRANSFER.replace('/', '.'), FruitfulProvider.JEI_TRANSFER.replace('/', '.'), target); }
        catch (Throwable ex) {
            StringBuilder messages = new StringBuilder();
            for (var cause = ex; cause != null; cause = cause.getCause()) messages.append(cause.getClass().getName()).append(": ").append(cause.getMessage()).append("\n");
            if (!mode.equals("raw115") || !messages.toString().contains("InvalidInjectionException") || !messages.toString().contains("unexpected argument type") || !messages.toString().contains("AbstractContainerMenu")) throw ex;
            check(messages.toString().contains("fruits$useVanillaBrewingStandMenuType"), "Reproduced the exact upstream wrapper incompatibility");
            Files.writeString(evidence, "{\"status\":\"PASS_EXPECTED_UPSTREAM_REPRODUCTION\",\"mode\":\"" + mode + "\",\"checks\":" + checks + "}\n");
            System.out.println("PASS " + mode + " reproduced exact upstream failure; checks=" + checks); return;
        }
        check(!mode.equals("raw115"), "Unadapted current mixin must reproduce failure");
        check(!Arrays.equals(target, after), "Actual MixinExtras transformation changed target");
        var result = node(after);
        var hooks = result.methods.stream().filter(m -> m.name.contains("fruits$useVanillaBrewingStandMenuType")).toList();
        check(hooks.size() == 1, "Exactly one upstream-derived injected handler");
        if (mode.equals("patched115")) {
            var hook = hooks.getFirst();
            check((hook.access & Opcodes.ACC_STATIC) != 0 && hook.desc.equals("(L" + FruitfulProvider.MENU + ";)L" + FruitfulProvider.MENU + ";"), "Expected static return normalizer");
            var lookup = result.methods.stream().filter(m -> m.name.equals("getMenuType")).findFirst().orElseThrow();
            int calls = 0, returns = 0;
            for (var instruction : lookup.instructions) {
                if (instruction.getOpcode() == Opcodes.ARETURN) returns++;
                if (instruction instanceof MethodInsnNode call && call.name.equals(hook.name)) calls++;
            }
            check(calls == 2 && returns == 2, "Both normal and exception-fallback returns normalized");
            new Analyzer<BasicValue>(new BasicVerifier()).analyze(result.name, hook); checks++;
            new Analyzer<BasicValue>(new BasicVerifier()).analyze(result.name, lookup); checks++;
            execute(result, hook, lookup);
        } else check(hooks.getFirst().desc.contains("Ljava/lang/Class;"), "Legacy wrapper contract retained");
        Files.write(resources.resolve("RecipeTransferManager.transformed.class"), after);
        Files.writeString(evidence, "{\"status\":\"PASS_NATIVE_MIXINEXTRAS_TRANSFORMATION\",\"mode\":\"" + mode + "\",\"checks\":" + checks + "}\n");
        System.out.println("PASS " + mode + " actual MixinExtras transformation; checks=" + checks);
    }
}
