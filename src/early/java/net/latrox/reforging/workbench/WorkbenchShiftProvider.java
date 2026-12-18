package net.latrox.reforging.workbench;

import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import net.neoforged.neoforgespi.transformation.*;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;

/** Excludes the Workbench result preview from transfers into player inventory. */
public final class WorkbenchShiftProvider implements ClassProcessorProvider, Opcodes {
    public static final String TARGET = "com/mrcrayfish/furniture/refurbished/inventory/WorkbenchMenu";
    public static final String HASH = "a69f58a230bc16c7f37a90a245c98e6f2d4f3807acb964f4b8f5ae65a72b3b76";
    private static final String PARENT = "com/mrcrayfish/furniture/refurbished/inventory/SimpleContainerMenu";
    private static final String CONTAINER = "net/minecraft/world/Container";
    private static final String LIST = "net/minecraft/core/NonNullList";
    private static final String STACK = "Lnet/minecraft/world/item/ItemStack;";
    private static final String QUICK_MOVE = "(Lnet/minecraft/world/entity/player/Player;I)" + STACK;
    private static final String TRANSFER = "(" + STACK + "IIZ)Z";

    @Override public void createProcessors(Context context, Collector collector) { collector.add(new Processor()); }

    public static final class Processor implements ClassProcessor {
        @Override public ProcessorName name() { return new ProcessorName("reforging", "workbench_shift_range"); }
        @Override public Set<ProcessorName> runsBefore() { return Set.of(ClassProcessorIds.MIXIN); }
        @Override public boolean handlesClass(SelectionContext context) {
            return !context.empty() && TARGET.equals(context.type().getInternalName());
        }
        @Override public ComputeFlags processClass(TransformationContext context) {
            verify(context.node().name, context.initialSha256());
            rewrite(context.node());
            context.audit("Excluded the Workbench result preview from both outbound player-inventory transfer ranges; input range and crafting unchanged");
            org.slf4j.LoggerFactory.getLogger("ReForgingWorkbench").info(
                "[REFORGING] Applied guarded Refurbished Furniture Workbench shift-transfer compatibility");
            return ComputeFlags.COMPUTE_FRAMES;
        }
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }

    public static void verify(String name, byte[] hash) {
        require(TARGET.equals(name) && HASH.equals(HexFormat.of().formatHex(hash)),
            "ReForging Workbench compatibility requires review after a relevant Refurbished Furniture class update: " + name);
    }

    private static boolean call(AbstractInsnNode instruction, int opcode, String owner, String name, String descriptor) {
        return instruction instanceof MethodInsnNode method && method.getOpcode() == opcode
            && method.owner.equals(owner) && method.name.equals(name) && method.desc.equals(descriptor)
            && method.itf == (opcode == INVOKEINTERFACE);
    }

    private static boolean local(AbstractInsnNode instruction, int opcode, int slot) {
        return instruction instanceof VarInsnNode variable && variable.getOpcode() == opcode && variable.var == slot;
    }

    private static boolean field(AbstractInsnNode instruction, String name, String descriptor) {
        return instruction instanceof FieldInsnNode value && value.getOpcode() == GETFIELD
            && value.owner.equals(TARGET) && value.name.equals(name) && value.desc.equals(descriptor);
    }

    public static void rewrite(ClassNode node) {
        require(TARGET.equals(node.name) && PARENT.equals(node.superName), "Unexpected Workbench menu hierarchy");
        require(node.fields.stream().filter(f -> f.name.equals("resultSlot")
            && f.desc.equals("Lnet/minecraft/world/inventory/Slot;") && f.access == (ACC_PRIVATE | ACC_FINAL)).count() == 1,
            "Unexpected Workbench result slot field");
        var methods = node.methods.stream().filter(m -> m.name.equals("quickMoveStack") && m.desc.equals(QUICK_MOVE)).toList();
        require(methods.size() == 1, "Expected one Workbench quick-transfer method");
        MethodNode method = methods.getFirst();
        require((method.access & (ACC_PUBLIC | ACC_STATIC | ACC_ABSTRACT | ACC_NATIVE)) == ACC_PUBLIC
            && method.tryCatchBlocks.isEmpty(), "Unexpected Workbench quick-transfer structure");
        var instructions = new ArrayList<AbstractInsnNode>();
        for (var instruction : method.instructions) if (instruction.getOpcode() >= 0) instructions.add(instruction);
        var transfers = new ArrayList<Integer>();
        var sizes = new ArrayList<Integer>();
        for (int index = 0; index < instructions.size(); index++) {
            if (call(instructions.get(index), INVOKEVIRTUAL, TARGET, "moveItemStackTo", TRANSFER)) transfers.add(index);
            if (call(instructions.get(index), INVOKEINTERFACE, CONTAINER, "getContainerSize", "()I")) sizes.add(index);
        }
        require(transfers.size() == 3 && sizes.size() == 4, "Unexpected Workbench transfer/size calls");
        var starts = new ArrayList<AbstractInsnNode>();
        for (int index : transfers.subList(0, 2)) {
            require(index >= 9, "Incomplete Workbench outbound transfer");
            List<AbstractInsnNode> block = instructions.subList(index - 9, index);
            require(local(block.get(0), ALOAD, 0) && local(block.get(1), ALOAD, 5)
                && local(block.get(2), ALOAD, 0) && field(block.get(3), "container", "L" + CONTAINER + ";")
                && call(block.get(4), INVOKEINTERFACE, CONTAINER, "getContainerSize", "()I")
                && local(block.get(5), ALOAD, 0) && field(block.get(6), "slots", "L" + LIST + ";")
                && call(block.get(7), INVOKEVIRTUAL, LIST, "size", "()I") && block.get(8).getOpcode() == ICONST_1,
                "Native Workbench outbound transfer changed or compatibility already applied");
            starts.add(block.get(4));
        }
        int inbound = transfers.get(2);
        require(inbound >= 7, "Incomplete Workbench inbound transfer");
        List<AbstractInsnNode> input = instructions.subList(inbound - 7, inbound);
        require(local(input.get(0), ALOAD, 0) && local(input.get(1), ALOAD, 5) && input.get(2).getOpcode() == ICONST_0
            && local(input.get(3), ALOAD, 0) && field(input.get(4), "container", "L" + CONTAINER + ";")
            && call(input.get(5), INVOKEINTERFACE, CONTAINER, "getContainerSize", "()I") && input.get(6).getOpcode() == ICONST_0,
            "Native Workbench input transfer range changed");
        int comparison = sizes.get(1);
        require(comparison >= 3 && comparison + 1 < instructions.size()
            && local(instructions.get(comparison - 3), ILOAD, 2)
            && local(instructions.get(comparison - 2), ALOAD, 0)
            && field(instructions.get(comparison - 1), "container", "L" + CONTAINER + ";")
            && instructions.get(comparison + 1).getOpcode() == IF_ICMPGE,
            "Native Workbench input-slot comparison changed");
        require(starts.get(0) == instructions.get(sizes.get(0)) && starts.get(1) == instructions.get(sizes.get(2))
            && input.get(5) == instructions.get(sizes.get(3)), "Unexpected Workbench range order");

        // Native layout: inputs [0, 12), result preview 12, player [13, 49).
        // Only outbound starts skip the additional result slot. Never extend
        // the inverse input range or change recipe/result-slot callbacks.
        for (var start : starts) {
            var addition = new InsnList();
            addition.add(new InsnNode(ICONST_1));
            addition.add(new InsnNode(IADD));
            method.instructions.insert(start, addition);
        }
        method.maxStack += 1;
    }
}
