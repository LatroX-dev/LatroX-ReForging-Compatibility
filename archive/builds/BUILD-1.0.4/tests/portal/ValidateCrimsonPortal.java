import java.nio.file.*;
import java.util.*;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import org.spongepowered.asm.launch.MixinBootstrap;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.service.MixinService;
import net.latrox.reforging.encounters.CrimsonPortalMixinPlugin;

public final class ValidateCrimsonPortal {
    private static int checks;
    private static void check(boolean pass, String message) {
        checks++;
        if (!pass) throw new AssertionError(message);
    }
    private static ClassNode read(byte[] raw) {
        var node = new ClassNode(); new ClassReader(raw).accept(node, 0); return node;
    }
    private static byte[] isolatedMethod(MethodNode method) {
        var out = new ClassWriter(0);
        out.visit(Opcodes.V25, Opcodes.ACC_PUBLIC, "MethodPreservation", null, "java/lang/Object", null);
        method.accept(out); out.visitEnd(); return out.toByteArray();
    }
    private static class Loader extends ClassLoader {
        Class<?> define(byte[] data) { return defineClass(null, data, 0, data.length); }
    }
    public static void main(String[] args) throws Exception {
        String name = CrimsonPortalMixinPlugin.TARGET;
        byte[] original;
        try (var in = ValidateCrimsonPortal.class.getClassLoader().getResourceAsStream(name.replace('.', '/') + ".class")) {
            original = Objects.requireNonNull(in).readAllBytes();
        }
        CrimsonPortalMixinPlugin.verifyOriginal(original); checks++;
        byte[] changed = original.clone(); changed[changed.length - 1] ^= 1;
        try { CrimsonPortalMixinPlugin.verifyOriginal(changed); throw new AssertionError("Changed native target accepted"); }
        catch (IllegalStateException expected) { check(expected.getMessage().contains("Native class changed"), "Wrong guard error"); }

        System.setProperty("mixin.debug.countInjections", "true");
        MixinBootstrap.init();
        MixinEnvironment.getDefaultEnvironment().setSide(args[0].equals("CLIENT")
                ? MixinEnvironment.Side.CLIENT : MixinEnvironment.Side.SERVER);
        Mixins.addConfiguration("reforging_crimson_encounters.mixins.json");
        var transformer = ((NativeMixinService)MixinService.getService()).factory().createTransformer();
        MixinEnvironment.getDefaultEnvironment().setActiveTransformer(transformer);
        byte[] after = transformer.transformClassBytes(name, name, original);
        check(!Arrays.equals(original, after), "Common encounter mixin did not apply on " + args[0]);
        var beforeNode = read(original); var afterNode = read(after);
        var tick = afterNode.methods.stream().filter(m -> m.name.equals("tick") && m.desc.equals("()V")).findFirst().orElseThrow();
        Map<String, MethodNode> hooks = new HashMap<>();
        for (var m : afterNode.methods) {
            for (var part : List.of("crimsonApproachRange", "crimsonLocalLimit", "crimsonSummonDelay"))
                if (m.name.contains("reforging$" + part)) hooks.put(part, m);
        }
        check(hooks.size() == 3, "Unexpected number of injected handlers");
        Map<String, Integer> calls = new HashMap<>(); int playerCalls = 0, scanCalls = 0;
        for (var insn : tick.instructions) {
            if (!(insn instanceof MethodInsnNode call)) continue;
            for (var e : hooks.entrySet()) if (call.name.equals(e.getValue().name)) calls.merge(e.getKey(), 1, Integer::sum);
            if (call.name.equals("getNearestPlayer")) {
                playerCalls++;
                check(call.getPrevious() instanceof MethodInsnNode h && h.name.equals(hooks.get("crimsonApproachRange").name),
                        "Player activation/summon scan does not use the narrowed range");
            }
            if (call.name.equals("cultistsNear")) {
                scanCalls++;
                check(call.getPrevious() instanceof LdcInsnNode ldc && Double.valueOf(32.0).equals(ldc.cst),
                        "Existing minion count radius must remain 32 blocks");
            }
        }
        check(playerCalls == 2 && scanCalls == 1, "Unexpected native proximity APIs");
        check(calls.equals(Map.of("crimsonApproachRange", 2, "crimsonLocalLimit", 3, "crimsonSummonDelay", 2)), "Wrong injection sites " + calls);
        for (var before : beforeNode.methods) {
            if (before.name.equals("tick") && before.desc.equals("()V")) continue;
            var kept = afterNode.methods.stream().filter(m -> m.name.equals(before.name) && m.desc.equals(before.desc)).findFirst().orElseThrow();
            check(Arrays.equals(isolatedMethod(before), isolatedMethod(kept)), "Changed unrelated native method " + before.name);
        }

        // Execute the actual transformed handler bytecode without loading Minecraft's world bootstrap.
        var executable = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        executable.visit(Opcodes.V25, Opcodes.ACC_PUBLIC, "TransformedEncounterHandlers", null, "java/lang/Object", null);
        var init = executable.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode(); init.visitVarInsn(Opcodes.ALOAD,0); init.visitMethodInsn(Opcodes.INVOKESPECIAL,"java/lang/Object","<init>","()V",false);
        init.visitInsn(Opcodes.RETURN); init.visitMaxs(0,0); init.visitEnd();
        for (var m : hooks.values()) { m.access = Opcodes.ACC_PUBLIC; m.accept(executable); }
        executable.visitEnd();
        var loaded = new Loader().define(executable.toByteArray()); var instance = loaded.getConstructor().newInstance();
        check(loaded.getMethod(hooks.get("crimsonApproachRange").name, double.class).invoke(instance,32.0).equals(12.0), "Wrong approach radius");
        var cap = loaded.getMethod(hooks.get("crimsonLocalLimit").name,int.class);
        for (int n : new int[]{2,4,6}) check(cap.invoke(instance,n).equals(n/2), "Wrong difficulty cap " + n);
        var delay = loaded.getMethod(hooks.get("crimsonSummonDelay").name,int.class);
        int base = (Integer)delay.invoke(instance,50), bound = (Integer)delay.invoke(instance,50);
        check(base == 200 && base+bound-1 == 399, "Wrong min/max summon interval");
        Files.write(Path.of(args[1], "LesserPortal-" + args[0] + ".transformed.class"), after);
        System.out.println("PASS " + args[0] + ": " + checks + " native-transform, original-bytecode-preservation, target-guard and executable-handler checks");
    }
}
