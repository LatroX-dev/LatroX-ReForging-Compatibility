package net.latrox.reforging.initsafety;

import java.util.Arrays;
import java.util.List;
import java.util.Set;
import net.neoforged.neoforgespi.transformation.*;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;

/** Drops key events delivered by the early window before Minecraft finishes initialization.
 * Uses only ASM in the early module; neither game classes nor original archives are loaded/changed. */
public final class KeyboardInitProvider implements ClassProcessorProvider, Opcodes {
    public static final String TARGET = "net/minecraft/client/KeyboardHandler";
    public static final String MINECRAFT = "net/minecraft/client/Minecraft";
    public static final String TRACKER = "com/mojang/blaze3d/platform/FramerateLimitTracker";
    public static final String WINDOW = "com/mojang/blaze3d/platform/Window";
    public static final String KEY_DESC = "(JILnet/minecraft/client/input/KeyEvent;)V";

    @Override public void createProcessors(Context context, Collector collector) {
        collector.add(new Processor());
    }

    public static final class Processor implements ClassProcessor {
        @Override public ProcessorName name() {
            return new ProcessorName("reforging", "keyboard_initialization_guard");
        }
        @Override public Set<ProcessorName> runsBefore() { return Set.of(ClassProcessorIds.MIXIN); }
        @Override public boolean handlesClass(SelectionContext context) {
            return !context.empty() && TARGET.equals(context.type().getInternalName());
        }
        @Override public ComputeFlags processClass(TransformationContext context) {
            boolean changed = rewrite(context.node());
            context.audit(changed ? "Drop early key events until the framerate tracker exists"
                    : "Keyboard initialization guard already present");
            return changed ? ComputeFlags.COMPUTE_FRAMES : ComputeFlags.SIMPLE_REWRITE;
        }
    }

    /** Validate every assumption before mutation. Return false for our already guarded prologue. */
    public static boolean rewrite(ClassNode node) {
        require(TARGET.equals(node.name), "unexpected class");
        List<FieldNode> fields = node.fields.stream().filter(f -> f.name.equals("minecraft")).toList();
        require(fields.size() == 1 && fields.get(0).desc.equals("L" + MINECRAFT + ";")
                && (fields.get(0).access & ACC_STATIC) == 0, "missing or changed Minecraft field");
        List<MethodNode> methods = node.methods.stream().filter(m -> m.name.equals("keyPress")).toList();
        require(methods.size() == 1 && methods.get(0).desc.equals(KEY_DESC),
                "missing, ambiguous or changed keyPress signature");
        MethodNode method = methods.get(0);
        require((method.access & (ACC_STATIC | ACC_ABSTRACT | ACC_NATIVE)) == 0,
                "changed keyPress method kind");
        List<AbstractInsnNode> code = Arrays.stream(method.instructions.toArray())
                .filter(i -> i.getOpcode() >= 0).toList();
        require(code.size() > 21, "incomplete keyPress body");
        require(var(code.get(0), ALOAD, 0) && minecraftField(code.get(1))
                && call(code.get(2), MINECRAFT, "getWindow", "()L" + WINDOW + ";")
                && var(code.get(3), ASTORE, 5) && var(code.get(4), LLOAD, 1)
                && var(code.get(5), ALOAD, 5) && call(code.get(6), WINDOW, "handle", "()J")
                && code.get(7).getOpcode() == LCMP
                && code.get(8) instanceof JumpInsnNode windowJump && windowJump.getOpcode() == IFNE
                && firstCode(windowJump.label) == code.get(code.size() - 1)
                && code.get(code.size() - 1).getOpcode() == RETURN,
                "changed native window rejection prologue");
        require(var(code.get(9), ALOAD, 0) && minecraftField(code.get(10))
                && call(code.get(11), MINECRAFT, "getFramerateLimitTracker", "()L" + TRACKER + ";"),
                "changed tracker acquisition");
        require(countCalls(method, MINECRAFT, "getFramerateLimitTracker") == 1
                && countCalls(method, TRACKER, "onInputReceived") == 1,
                "missing or ambiguous tracker hook");

        boolean guarded = code.get(12).getOpcode() == DUP;
        int inputIndex = guarded ? 16 : 12;
        if (guarded) {
            require(code.get(13) instanceof JumpInsnNode ready && ready.getOpcode() == IFNONNULL
                    && firstCode(ready.label) == code.get(inputIndex)
                    && code.get(14).getOpcode() == POP && code.get(15).getOpcode() == RETURN,
                    "changed existing initialization guard");
        }
        AbstractInsnNode input = code.get(inputIndex);
        require(call(input, TRACKER, "onInputReceived", "()V"), "changed input notification");
        require(var(code.get(inputIndex + 1), ALOAD, 0) && minecraftField(code.get(inputIndex + 2))
                && field(code.get(inputIndex + 3), GETFIELD, MINECRAFT, "options", "Lnet/minecraft/client/Options;")
                && var(code.get(inputIndex + 4), ASTORE, 6), "changed normal-input continuation");
        int boundary = method.instructions.indexOf(code.get(inputIndex + 1));
        for (TryCatchBlockNode handler : method.tryCatchBlocks) {
            require(method.instructions.indexOf(handler.start) >= boundary,
                    "exception handler covers initialization prologue");
        }
        // No existing edge may bypass the new guard and jump directly into its stack-dependent region.
        for (AbstractInsnNode instruction : method.instructions) {
            if (guarded && instruction == code.get(13)) continue;
            if (instruction instanceof JumpInsnNode jump) requireOutsideHook(jump.label, code, inputIndex);
            if (instruction instanceof TableSwitchInsnNode table) {
                requireOutsideHook(table.dflt, code, inputIndex);
                for (LabelNode label : table.labels) requireOutsideHook(label, code, inputIndex);
            }
            if (instruction instanceof LookupSwitchInsnNode lookup) {
                requireOutsideHook(lookup.dflt, code, inputIndex);
                for (LabelNode label : lookup.labels) requireOutsideHook(label, code, inputIndex);
            }
        }
        if (guarded) return false;

        // Keep the original getter result. Null drops the complete premature event; a live tracker
        // receives exactly the original notification and all original handling continues unchanged.
        InsnList guard = new InsnList();
        LabelNode ready = new LabelNode();
        guard.add(new InsnNode(DUP));
        guard.add(new JumpInsnNode(IFNONNULL, ready));
        guard.add(new InsnNode(POP));
        guard.add(new InsnNode(RETURN));
        guard.add(ready);
        method.instructions.insertBefore(input, guard);
        method.maxStack = Math.max(method.maxStack, 2);
        return true;
    }

    private static void requireOutsideHook(LabelNode label, List<AbstractInsnNode> code, int last) {
        int target = code.indexOf(firstCode(label));
        require(target < 9 || target > last, "unexpected branch into tracker hook");
    }
    private static long countCalls(MethodNode method, String owner, String name) {
        return Arrays.stream(method.instructions.toArray()).filter(i -> i instanceof MethodInsnNode m
                && m.owner.equals(owner) && m.name.equals(name)).count();
    }
    private static AbstractInsnNode firstCode(AbstractInsnNode node) {
        while (node != null && node.getOpcode() < 0) node = node.getNext();
        return node;
    }
    private static boolean var(AbstractInsnNode node, int opcode, int local) {
        return node instanceof VarInsnNode v && v.getOpcode() == opcode && v.var == local;
    }
    private static boolean minecraftField(AbstractInsnNode node) {
        return field(node, GETFIELD, TARGET, "minecraft", "L" + MINECRAFT + ";");
    }
    private static boolean field(AbstractInsnNode node, int opcode, String owner, String name, String desc) {
        return node instanceof FieldInsnNode f && f.getOpcode() == opcode && f.owner.equals(owner)
                && f.name.equals(name) && f.desc.equals(desc);
    }
    private static boolean call(AbstractInsnNode node, String owner, String name, String desc) {
        return node instanceof MethodInsnNode m && m.getOpcode() == INVOKEVIRTUAL && !m.itf
                && m.owner.equals(owner) && m.name.equals(name) && m.desc.equals(desc);
    }
    private static void require(boolean condition, String detail) {
        if (!condition) throw new IllegalStateException("ReForging keyboard initialization: " + detail);
    }
}
