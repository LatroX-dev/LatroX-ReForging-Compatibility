package net.latrox.reforging.ftbwaypoints;

import java.util.List;
import java.util.Set;
import net.neoforged.neoforgespi.transformation.*;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;

/** Snapshots queued client map changes before FTB Chunks releases its waypoint managers. */
public final class WaypointPersistenceProvider implements ClassProcessorProvider {
    public static final String TARGET = "dev/ftb/mods/ftbchunks/client/map/MapManager";
    private static final String QUEUE = "dev/ftb/mods/ftbchunks/client/ClientTaskQueue";
    private static final String DIMENSION = "dev/ftb/mods/ftbchunks/client/map/MapDimension";

    @Override
    public void createProcessors(Context context, Collector collector) {
        collector.add(new PersistenceProcessor());
    }

    public static final class PersistenceProcessor implements ClassProcessor {
        @Override public ProcessorName name() {
            return new ProcessorName("reforging", "ftb_waypoint_shutdown_persistence");
        }
        @Override public Set<ProcessorName> runsBefore() { return Set.of(ClassProcessorIds.MIXIN); }
        @Override public boolean handlesClass(SelectionContext context) {
            return !context.empty() && TARGET.equals(context.type().getInternalName());
        }
        @Override public ComputeFlags processClass(TransformationContext context) {
            boolean changed = rewrite(context.node());
            context.audit(changed ? "Snapshot pending FTB map changes before release"
                                  : "FTB map shutdown already snapshots before release");
            return ComputeFlags.SIMPLE_REWRITE;
        }
    }

    /** Guard the actual lifecycle, not a patch-version string. Returns false for an already safe order. */
    public static boolean rewrite(ClassNode node) {
        require(TARGET.equals(node.name), "unexpected class");
        require(node.fields.stream().anyMatch(f -> f.name.equals("instance")
                && f.desc.equals("L" + TARGET + ";") && (f.access & Opcodes.ACC_STATIC) != 0),
                "missing static map instance");
        List<MethodNode> methods = node.methods.stream()
                .filter(m -> m.name.equals("shutdown") && m.desc.equals("()V")).toList();
        require(methods.size() == 1, "missing or ambiguous shutdown");
        MethodNode method = methods.get(0);
        require((method.access & Opcodes.ACC_STATIC) != 0 && method.tryCatchBlocks.isEmpty(),
                "changed shutdown control flow");
        List<AbstractInsnNode> code = java.util.Arrays.stream(method.instructions.toArray())
                .filter(i -> i.getOpcode() >= 0).toList();
        require(code.size() == 11 || code.size() == 12, "changed shutdown instruction count");
        int suffix = code.size() - 4;
        require(field(code.get(0), Opcodes.GETSTATIC) && code.get(1) instanceof JumpInsnNode jump
                && jump.getOpcode() == Opcodes.IFNULL
                && firstCode(jump.label) == code.get(code.size() - 1)
                && field(code.get(2), Opcodes.GETSTATIC)
                && call(code.get(3), Opcodes.INVOKEVIRTUAL, TARGET, "saveAllRegions")
                && call(code.get(suffix), Opcodes.INVOKESTATIC, DIMENSION, "clearCurrentDimension")
                && code.get(suffix + 1).getOpcode() == Opcodes.ACONST_NULL
                && field(code.get(suffix + 2), Opcodes.PUTSTATIC)
                && code.get(suffix + 3).getOpcode() == Opcodes.RETURN,
                "changed shutdown save/release boundary");
        boolean original = code.size() == 11 && field(code.get(4), Opcodes.GETSTATIC)
                && call(code.get(5), Opcodes.INVOKEVIRTUAL, TARGET, "release") && flush(code.get(6));
        boolean alreadySafe = flush(code.get(4)) && field(code.get(5), Opcodes.GETSTATIC)
                && call(code.get(6), Opcodes.INVOKEVIRTUAL, TARGET, "release")
                && (code.size() == 11 || flush(code.get(7)));
        require(original || alreadySafe, "unrecognized shutdown release order");
        if (alreadySafe) return false;

        // The existing post-release flush remains. This earlier flush makes MapDimension capture
        // its live waypoint collection before release() clears it and lazy loading can reread disk.
        method.instructions.insertBefore(code.get(4), new MethodInsnNode(Opcodes.INVOKESTATIC,
                QUEUE, "flushTasks", "()V", false));
        return true;
    }

    private static AbstractInsnNode firstCode(AbstractInsnNode node) {
        while (node != null && node.getOpcode() < 0) node = node.getNext();
        return node;
    }
    private static boolean field(AbstractInsnNode node, int opcode) {
        return node instanceof FieldInsnNode field && field.getOpcode() == opcode
                && field.owner.equals(TARGET) && field.name.equals("instance")
                && field.desc.equals("L" + TARGET + ";");
    }
    private static boolean call(AbstractInsnNode node, int opcode, String owner, String name) {
        return node instanceof MethodInsnNode call && call.getOpcode() == opcode && !call.itf
                && call.owner.equals(owner) && call.name.equals(name) && call.desc.equals("()V");
    }
    private static boolean flush(AbstractInsnNode node) {
        return call(node, Opcodes.INVOKESTATIC, QUEUE, "flushTasks");
    }
    private static void require(boolean condition, String detail) {
        if (!condition) throw new IllegalStateException("ReForging FTB waypoint persistence: " + detail);
    }
}
