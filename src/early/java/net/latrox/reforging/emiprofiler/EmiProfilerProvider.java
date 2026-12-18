package net.latrox.reforging.emiprofiler;

import java.util.HexFormat;
import java.util.Set;
import net.neoforged.neoforgespi.transformation.*;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;

/** Repairs only the reviewed tooltip profiling scope, in memory. */
public final class EmiProfilerProvider implements ClassProcessorProvider, Opcodes {
    public static final String TARGET = "dev/emi/emi/screen/EmiScreenManager";
    public static final String HASH = "b130441f15f57baca0a13aa0606ed6ef39c0045b08fbc73ee5fa33e85c2d72d7";
    // Reviewed SEMI 1.1.24 baseline and PF-EMI 2.0.0+26.1.2 tooltip profiler scope.
    public static final Set<String> REVIEWED_HASHES = Set.of(
            HASH,
            "246ae53abbe7d618c5afc27211d054d7ace59a750994c22e6c864754991cde51");
    public static final String PROFILER = "dev/emi/emi/runtime/EmiProfiler";
    public static final String METHOD = "renderCurrentTooltip";
    public static final String DESC = "(Ldev/emi/emi/runtime/EmiDrawContext;IIFLdev/emi/emi/screen/EmiScreenBase;)V";

    @Override public void createProcessors(Context context, Collector collector) { collector.add(new Processor()); }

    public static final class Processor implements ClassProcessor {
        @Override public ProcessorName name() { return new ProcessorName("reforging", "emi_tooltip_profiler"); }
        @Override public Set<ProcessorName> runsBefore() { return Set.of(ClassProcessorIds.MIXIN); }
        @Override public boolean handlesClass(SelectionContext context) {
            return !context.empty() && TARGET.equals(context.type().getInternalName()) &&
                net.neoforged.fml.loading.FMLEnvironment.getDist().isClient();
        }
        @Override public ComputeFlags processClass(TransformationContext context) {
            check(REVIEWED_HASHES.contains(HexFormat.of().formatHex(context.initialSha256())),
                "ReForging tooltip profiling requires review after upstream update");
            rewrite(context.node());
            context.audit("Balanced reviewed EMI tooltip profiling scope; original archive unchanged");
            org.slf4j.LoggerFactory.getLogger("ReForgingEmiProfiler").info(
                "[REFORGING] Applied guarded EMI tooltip-profiler scope compatibility");
            return ComputeFlags.COMPUTE_MAXS;
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }

    public static void rewrite(ClassNode target) {
        check(TARGET.equals(target.name), "Unexpected tooltip profiling target");
        var methods = target.methods.stream().filter(m -> METHOD.equals(m.name) && DESC.equals(m.desc)).toList();
        check(methods.size() == 1, "Expected one tooltip method");
        MethodNode method = methods.getFirst();
        check((method.access & (ACC_PRIVATE | ACC_STATIC)) == (ACC_PRIVATE | ACC_STATIC), "Tooltip access changed");
        MethodInsnNode anchor = null;
        int profilerCalls = 0, pops = 0, starts = 0;
        for (var instruction : method.instructions) {
            if (!(instruction instanceof MethodInsnNode call) || !PROFILER.equals(call.owner)) continue;
            profilerCalls++;
            check(call.getOpcode() == INVOKESTATIC && !call.itf, "Profiler call kind changed");
            if (call.name.equals("pop") && call.desc.equals("()V")) { pops++; continue; }
            var previous = call.getPrevious();
            while (previous != null && previous.getOpcode() < 0) previous = previous.getPrevious();
            if (call.name.equals("swap") && call.desc.equals("(Ljava/lang/String;)V") &&
                previous instanceof LdcInsnNode literal && "hover".equals(literal.cst)) {
                anchor = call; starts++;
            }
        }
        check(profilerCalls == 3 && starts == 1 && pops == 2, "Unexpected tooltip profiling scope");
        // The two original pops are the normal/finally branches of the same scope.
        // swap pops the caller's scope first; push creates the missing owned scope.
        // The static descriptor and JVM operand stack are identical.
        anchor.name = "push";
    }
}
