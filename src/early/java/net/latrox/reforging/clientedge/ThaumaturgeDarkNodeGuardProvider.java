package net.latrox.reforging.clientedge;

import java.util.List;
import java.util.Set;
import net.neoforged.neoforgespi.transformation.*;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;

/**
 * Disables automatic Dark Node Angry Zombie guard spawning in
 * {@code com.leclowndu93150.thaumaturge.content.aura.node.NodeTypeBehavior.spawnGuard} so
 * players can build in and use Eerie / Dark Node areas without continuous light-ignoring
 * Angry Zombie spawns around every Dark Node.
 *
 * <p>Preserves all other Thaumaturge node mechanics (vis/aura, biome paint/revert, pure and
 * tainted node behaviors) and leaves normal nighttime Overworld Angry Zombie spawns untouched.
 * Pure ASM in the early layer; loads zero game or Thaumaturge classes directly.
 */
public final class ThaumaturgeDarkNodeGuardProvider implements ClassProcessorProvider, Opcodes {
    public static final String TARGET = "com/leclowndu93150/thaumaturge/content/aura/node/NodeTypeBehavior";
    public static final String METHOD_NAME = "spawnGuard";
    public static final String METHOD_DESC =
            "(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;Lnet/minecraft/util/RandomSource;)V";

    @Override
    public void createProcessors(Context context, Collector collector) {
        collector.add(new Processor());
    }

    public static final class Processor implements ClassProcessor {
        @Override
        public ProcessorName name() {
            return new ProcessorName("reforging", "thaumaturge_dark_node_guard");
        }

        @Override
        public Set<ProcessorName> runsBefore() {
            return Set.of(ClassProcessorIds.MIXIN);
        }

        @Override
        public boolean handlesClass(SelectionContext context) {
            return !context.empty() && TARGET.equals(context.type().getInternalName());
        }

        @Override
        public ComputeFlags processClass(TransformationContext context) {
            boolean changed = rewrite(context.node());
            context.audit(changed
                    ? "Disable Thaumaturge Dark Node automatic Angry Zombie spawnGuard"
                    : "Thaumaturge Dark Node spawnGuard already disabled");
            return changed ? ComputeFlags.COMPUTE_FRAMES : ComputeFlags.SIMPLE_REWRITE;
        }
    }

    public static boolean rewrite(ClassNode node) {
        require(TARGET.equals(node.name), "unexpected class: " + node.name);
        List<MethodNode> methods = node.methods.stream()
                .filter(m -> m.name.equals(METHOD_NAME) && m.desc.equals(METHOD_DESC))
                .toList();
        require(methods.size() == 1, "missing or ambiguous NodeTypeBehavior.spawnGuard");
        MethodNode m = methods.get(0);
        require((m.access & ACC_STATIC) != 0 && (m.access & (ACC_ABSTRACT | ACC_NATIVE)) == 0,
                "changed spawnGuard method kind");

        AbstractInsnNode first = firstCode(m.instructions);
        if (first != null && first.getOpcode() == RETURN && nextCode(first) == null) {
            return false;
        }

        m.instructions.clear();
        if (m.tryCatchBlocks != null) {
            m.tryCatchBlocks.clear();
        }
        if (m.localVariables != null) {
            m.localVariables.clear();
        }
        m.instructions.add(new InsnNode(RETURN));
        m.maxStack = 0;
        m.maxLocals = 3;
        return true;
    }

    private static AbstractInsnNode firstCode(InsnList list) {
        for (AbstractInsnNode cur = list.getFirst(); cur != null; cur = cur.getNext()) {
            if (cur.getOpcode() >= 0) {
                return cur;
            }
        }
        return null;
    }

    private static AbstractInsnNode nextCode(AbstractInsnNode node) {
        for (AbstractInsnNode cur = node.getNext(); cur != null; cur = cur.getNext()) {
            if (cur.getOpcode() >= 0) {
                return cur;
            }
        }
        return null;
    }

    private static void require(boolean condition, String detail) {
        if (!condition) {
            throw new IllegalStateException("ReForging Thaumaturge Dark Node guard: " + detail);
        }
    }
}
