package net.latrox.reforging.farmland;

import java.util.HexFormat;
import java.util.Set;
import net.neoforged.neoforgespi.transformation.*;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;

/** Routes the reviewed RU override through the existing native farmland hook. */
public final class FarmlandProtectionProvider implements ClassProcessorProvider, Opcodes {
    public static final String TARGET = "net/regions_unexplored/block/type/dirt/RUFarmlandBlock";
    public static final String PARENT = "net/minecraft/world/level/block/FarmlandBlock";
    public static final String HASH = "9540ec89d4d098f8b43d3af88ade727b852f624a57cd014985284d182e1f2a2b";
    public static final String FALL = "(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/entity/Entity;D)V";
    public static final String CONVERT = "(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;)V";

    @Override public void createProcessors(Context context, Collector collector) { collector.add(new Processor()); }

    public static final class Processor implements ClassProcessor {
        @Override public ProcessorName name() { return new ProcessorName("reforging", "regions_farmland_trample"); }
        @Override public Set<ProcessorName> runsBefore() { return Set.of(ClassProcessorIds.MIXIN); }
        @Override public boolean handlesClass(SelectionContext context) {
            return !context.empty() && TARGET.equals(context.type().getInternalName());
        }
        @Override public ComputeFlags processClass(TransformationContext context) {
            require(HASH.equals(HexFormat.of().formatHex(context.initialSha256())),
                "ReForging farmland compatibility requires review after a Regions Unexplored update");
            rewrite(context.node());
            context.audit("Routed reviewed RU farmland fallOn through the native cancellable trample hook; original archive unchanged");
            org.slf4j.LoggerFactory.getLogger("ReForgingFarmland").info(
                "[REFORGING] Applied guarded Regions Unexplored farmland-trample compatibility");
            return ComputeFlags.COMPUTE_MAXS;
        }
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }

    public static void rewrite(ClassNode node) {
        require(TARGET.equals(node.name) && PARENT.equals(node.superName), "Unexpected RU farmland hierarchy");
        var matches = node.methods.stream().filter(m -> m.name.equals("fallOn") && m.desc.equals(FALL)).toList();
        require(matches.size() == 1, "Expected one RU fallOn override");
        var method = matches.getFirst();
        require((method.access & (ACC_PUBLIC | ACC_STATIC | ACC_ABSTRACT | ACC_NATIVE)) == ACC_PUBLIC,
            "Unexpected RU fallOn access");
        require(method.tryCatchBlocks.isEmpty(), "Unexpected RU fallOn exception handlers");
        MethodInsnNode conversion = null, delegated = null;
        int conversionCount = 0, delegateCount = 0, returns = 0;
        for (var instruction : method.instructions) {
            if (instruction.getOpcode() == RETURN) returns++;
            if (!(instruction instanceof MethodInsnNode call)) continue;
            if (call.name.equals("turnToDirt")) {
                require(call.getOpcode() == INVOKESTATIC && TARGET.equals(call.owner) && CONVERT.equals(call.desc) && !call.itf,
                    "Unexpected RU direct conversion");
                conversion = call; conversionCount++;
            }
            if (call.name.equals("fallOn")) {
                require(call.getOpcode() == INVOKESPECIAL && PARENT.equals(call.owner) && FALL.equals(call.desc) && !call.itf,
                    "Unexpected RU superclass fallOn");
                delegated = call; delegateCount++;
            }
        }
        require(conversionCount == 1 && delegateCount == 1 && returns == 1,
            "Expected one legacy RU conversion and one superclass delegation");
        require(method.instructions.indexOf(conversion) < method.instructions.indexOf(delegated),
            "RU conversion order changed");
        var preceding = delegated.getPrevious();
        for (int local = 5; local >= 0; local--) {
            while (preceding != null && preceding.getOpcode() < 0) preceding = preceding.getPrevious();
            require(preceding instanceof VarInsnNode load && load.var == local &&
                load.getOpcode() == (local == 5 ? DLOAD : ALOAD), "RU superclass argument layout changed");
            preceding = preceding.getPrevious();
        }
        var following = delegated.getNext();
        while (following != null && following.getOpcode() < 0) following = following.getNext();
        require(following != null && following.getOpcode() == RETURN, "RU superclass is not the final action");

        // RU's legacy prefix duplicates vanilla's conversion before calling super.
        // Delegate exactly once to the existing parent: NeoForge posts its cancellable
        // FarmlandTrampleEvent, and Block.fallOn still applies normal fall damage.
        // The pack's independent event handler supplies the protection policy.
        method.instructions.clear();
        if (method.localVariables != null) method.localVariables.clear();
        if (method.visibleLocalVariableAnnotations != null) method.visibleLocalVariableAnnotations.clear();
        if (method.invisibleLocalVariableAnnotations != null) method.invisibleLocalVariableAnnotations.clear();
        for (int local = 0; local <= 5; local++) {
            method.instructions.add(new VarInsnNode(local == 5 ? DLOAD : ALOAD, local));
        }
        method.instructions.add(new MethodInsnNode(INVOKESPECIAL, PARENT, "fallOn", FALL, false));
        method.instructions.add(new InsnNode(RETURN));
        method.maxLocals = 7;
        method.maxStack = 7;
    }
}
