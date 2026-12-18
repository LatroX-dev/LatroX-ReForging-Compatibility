package net.latrox.reforging.initsafety;

import java.util.Arrays;
import java.util.List;
import java.util.Set;
import net.neoforged.neoforgespi.transformation.*;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;

/**
 * Guards GLFW keyboard and mouse polling against out-of-range codes so unbound keybinds do not
 * emit {@code 65539: Invalid key -1} or {@code 65539: Invalid mouse button 99} error spam under
 * {@code Window.defaultErrorCallback}:
 * <ul>
 *   <li>{@code com.mojang.blaze3d.platform.InputConstants.isKeyDown(Window, int)}: returns
 *       {@code false} unless {@code key} is in GLFW's valid key range {@code [32..348]}.</li>
 *   <li>{@code org.anti_ad.mc.common.input.KeyCodes.isKeyDown(int)} (libIPN): returns
 *       {@code false} unless {@code keyCode} is either a valid GLFW key {@code [32..348]} or a
 *       valid libIPN-encoded GLFW mouse button {@code [-100..-93]} ({@code button = code + 100}
 *       in {@code [0..7]}), preventing {@code KEY_UNKNOWN (-1)} from calling
 *       {@code GLFW.glfwGetMouseButton(handle, 99)}.</li>
 * </ul>
 * Uses only ASM in the early module; neither game classes nor original mod archives are loaded
 * or modified.
 */
public final class KeyDownGuardProvider implements ClassProcessorProvider, Opcodes {
    public static final String TARGET = "com/mojang/blaze3d/platform/InputConstants";
    public static final String IPN_TARGET = "org/anti_ad/mc/common/input/KeyCodes";
    public static final String IPN_VANILLA = "org/anti_ad/mc/common/vanilla/Vanilla";
    public static final String WINDOW = "com/mojang/blaze3d/platform/Window";
    public static final String GLFW = "org/lwjgl/glfw/GLFW";
    public static final String METHOD_NAME = "isKeyDown";
    public static final String METHOD_DESC = "(Lcom/mojang/blaze3d/platform/Window;I)Z";
    public static final String IPN_METHOD_DESC = "(I)Z";
    public static final int MIN_GLFW_KEY = 32;
    public static final int MAX_GLFW_KEY = 348;
    public static final int MIN_IPN_MOUSE_KEY = -100;
    public static final int MAX_IPN_MOUSE_KEY = -93;

    @Override
    public void createProcessors(Context context, Collector collector) {
        collector.add(new Processor());
    }

    public static final class Processor implements ClassProcessor {
        @Override
        public ProcessorName name() {
            return new ProcessorName("reforging", "unknown_keydown_guard");
        }

        @Override
        public Set<ProcessorName> runsBefore() {
            return Set.of(ClassProcessorIds.MIXIN);
        }

        @Override
        public boolean handlesClass(SelectionContext context) {
            if (context.empty()) return false;
            String internal = context.type().getInternalName();
            return TARGET.equals(internal) || IPN_TARGET.equals(internal);
        }

        @Override
        public ComputeFlags processClass(TransformationContext context) {
            String internal = context.node().name;
            if (TARGET.equals(internal)) {
                boolean changed = rewrite(context.node());
                context.audit(changed
                        ? "Guard InputConstants.isKeyDown against invalid GLFW key codes (<32 or >348)"
                        : "InputConstants.isKeyDown invalid-key guard already present");
                return changed ? ComputeFlags.COMPUTE_FRAMES : ComputeFlags.SIMPLE_REWRITE;
            }
            if (IPN_TARGET.equals(internal)) {
                boolean changed = rewriteLibIpn(context.node());
                context.audit(changed
                        ? "Guard libIPN KeyCodes.isKeyDown against invalid GLFW key/mouse codes (including -1 -> button 99)"
                        : "libIPN KeyCodes.isKeyDown guard already present");
                return changed ? ComputeFlags.COMPUTE_FRAMES : ComputeFlags.SIMPLE_REWRITE;
            }
            throw new IllegalStateException("ReForging unknown keyDown guard: unexpected target " + internal);
        }
    }

    /** Validate every assumption before mutation. Return false when our exact guard is already present. */
    public static boolean rewrite(ClassNode node) {
        require(TARGET.equals(node.name), "unexpected class");
        List<MethodNode> methods = node.methods.stream()
                .filter(m -> m.name.equals(METHOD_NAME) && m.desc.equals(METHOD_DESC))
                .toList();
        require(methods.size() == 1, "missing or ambiguous isKeyDown method");
        MethodNode method = methods.get(0);
        require((method.access & ACC_STATIC) != 0
                && (method.access & (ACC_ABSTRACT | ACC_NATIVE)) == 0,
                "changed isKeyDown method kind");
        require(method.tryCatchBlocks.isEmpty(), "unexpected try-catch block in isKeyDown");

        List<AbstractInsnNode> code = Arrays.stream(method.instructions.toArray())
                .filter(i -> i.getOpcode() >= 0)
                .toList();

        if (code.size() == 18 && isGuardPrologue(code) && isVanillaBody(code, 8)) {
            return false;
        }
        require(code.size() == 10 && isVanillaBody(code, 0), "changed native isKeyDown body");

        AbstractInsnNode entry = code.get(0);
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof JumpInsnNode jump) {
                require(firstCode(jump.label) != entry, "unexpected branch to isKeyDown entry");
            }
        }

        InsnList guard = new InsnList();
        LabelNode invalid = new LabelNode();
        LabelNode valid = new LabelNode();
        guard.add(new VarInsnNode(ILOAD, 1));
        guard.add(new IntInsnNode(BIPUSH, MIN_GLFW_KEY));
        guard.add(new JumpInsnNode(IF_ICMPLT, invalid));
        guard.add(new VarInsnNode(ILOAD, 1));
        guard.add(new IntInsnNode(SIPUSH, MAX_GLFW_KEY));
        guard.add(new JumpInsnNode(IF_ICMPLE, valid));
        guard.add(invalid);
        guard.add(new InsnNode(ICONST_0));
        guard.add(new InsnNode(IRETURN));
        guard.add(valid);
        method.instructions.insertBefore(entry, guard);
        method.maxStack = Math.max(method.maxStack, 3);
        return true;
    }

    /** Guard libIPN KeyCodes.isKeyDown(int) so -1 (KEY_UNKNOWN) does not query GLFW mouse button 99. */
    public static boolean rewriteLibIpn(ClassNode node) {
        require(IPN_TARGET.equals(node.name), "unexpected libIPN class");
        List<MethodNode> methods = node.methods.stream()
                .filter(m -> m.name.equals(METHOD_NAME) && m.desc.equals(IPN_METHOD_DESC))
                .toList();
        require(methods.size() == 1, "missing or ambiguous libIPN isKeyDown method");
        MethodNode method = methods.get(0);
        require((method.access & (ACC_STATIC | ACC_ABSTRACT | ACC_NATIVE)) == 0,
                "changed libIPN isKeyDown method kind");
        require(method.tryCatchBlocks.isEmpty(), "unexpected try-catch block in libIPN isKeyDown");

        List<AbstractInsnNode> code = Arrays.stream(method.instructions.toArray())
                .filter(i -> i.getOpcode() >= 0)
                .toList();

        if (code.size() == 45 && isIpnGuardPrologue(code) && isIpnBody(code, 15)) {
            return false;
        }
        require(code.size() == 30 && isIpnBody(code, 0), "changed libIPN isKeyDown body");

        AbstractInsnNode entry = code.get(0);
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof JumpInsnNode jump) {
                require(firstCode(jump.label) != entry, "unexpected branch to libIPN isKeyDown entry");
            }
        }

        InsnList guard = new InsnList();
        LabelNode checkMouse = new LabelNode();
        LabelNode invalid = new LabelNode();
        LabelNode valid = new LabelNode();
        guard.add(new VarInsnNode(ILOAD, 1));
        guard.add(new IntInsnNode(BIPUSH, MIN_GLFW_KEY));
        guard.add(new JumpInsnNode(IF_ICMPLT, checkMouse));
        guard.add(new VarInsnNode(ILOAD, 1));
        guard.add(new IntInsnNode(SIPUSH, MAX_GLFW_KEY));
        guard.add(new JumpInsnNode(IF_ICMPLE, valid));
        guard.add(new JumpInsnNode(GOTO, invalid));
        guard.add(checkMouse);
        guard.add(new VarInsnNode(ILOAD, 1));
        guard.add(new IntInsnNode(BIPUSH, MIN_IPN_MOUSE_KEY));
        guard.add(new JumpInsnNode(IF_ICMPLT, invalid));
        guard.add(new VarInsnNode(ILOAD, 1));
        guard.add(new IntInsnNode(BIPUSH, MAX_IPN_MOUSE_KEY));
        guard.add(new JumpInsnNode(IF_ICMPLE, valid));
        guard.add(invalid);
        guard.add(new InsnNode(ICONST_0));
        guard.add(new InsnNode(IRETURN));
        guard.add(valid);
        method.instructions.insertBefore(entry, guard);
        method.maxStack = Math.max(method.maxStack, 3);
        return true;
    }

    private static boolean isGuardPrologue(List<AbstractInsnNode> code) {
        return var(code.get(0), ILOAD, 1)
                && intInsn(code.get(1), BIPUSH, MIN_GLFW_KEY)
                && jumpTo(code.get(2), IF_ICMPLT, code.get(6))
                && var(code.get(3), ILOAD, 1)
                && intInsn(code.get(4), SIPUSH, MAX_GLFW_KEY)
                && jumpTo(code.get(5), IF_ICMPLE, code.get(8))
                && code.get(6).getOpcode() == ICONST_0
                && code.get(7).getOpcode() == IRETURN;
    }

    private static boolean isVanillaBody(List<AbstractInsnNode> code, int base) {
        return var(code.get(base), ALOAD, 0)
                && call(code.get(base + 1), INVOKEVIRTUAL, WINDOW, "handle", "()J")
                && var(code.get(base + 2), ILOAD, 1)
                && call(code.get(base + 3), INVOKESTATIC, GLFW, "glfwGetKey", "(JI)I")
                && code.get(base + 4).getOpcode() == ICONST_1
                && jumpTo(code.get(base + 5), IF_ICMPNE, code.get(base + 8))
                && code.get(base + 6).getOpcode() == ICONST_1
                && jumpTo(code.get(base + 7), GOTO, code.get(base + 9))
                && code.get(base + 8).getOpcode() == ICONST_0
                && code.get(base + 9).getOpcode() == IRETURN;
    }

    private static boolean isIpnGuardPrologue(List<AbstractInsnNode> code) {
        return var(code.get(0), ILOAD, 1)
                && intInsn(code.get(1), BIPUSH, MIN_GLFW_KEY)
                && jumpTo(code.get(2), IF_ICMPLT, code.get(7))
                && var(code.get(3), ILOAD, 1)
                && intInsn(code.get(4), SIPUSH, MAX_GLFW_KEY)
                && jumpTo(code.get(5), IF_ICMPLE, code.get(15))
                && jumpTo(code.get(6), GOTO, code.get(13))
                && var(code.get(7), ILOAD, 1)
                && intInsn(code.get(8), BIPUSH, MIN_IPN_MOUSE_KEY)
                && jumpTo(code.get(9), IF_ICMPLT, code.get(13))
                && var(code.get(10), ILOAD, 1)
                && intInsn(code.get(11), BIPUSH, MAX_IPN_MOUSE_KEY)
                && jumpTo(code.get(12), IF_ICMPLE, code.get(15))
                && code.get(13).getOpcode() == ICONST_0
                && code.get(14).getOpcode() == IRETURN;
    }

    private static boolean isIpnBody(List<AbstractInsnNode> code, int base) {
        return field(code.get(base), GETSTATIC, IPN_VANILLA, "INSTANCE", "L" + IPN_VANILLA + ";")
                && call(code.get(base + 1), INVOKEVIRTUAL, IPN_VANILLA, "window", "()L" + WINDOW + ";")
                && call(code.get(base + 2), INVOKEVIRTUAL, WINDOW, "handle", "()J")
                && var(code.get(base + 3), LSTORE, 2)
                && var(code.get(base + 4), ILOAD, 1)
                && jumpTo(code.get(base + 5), IFLT, code.get(base + 15))
                && var(code.get(base + 6), LLOAD, 2)
                && var(code.get(base + 7), ILOAD, 1)
                && call(code.get(base + 8), INVOKESTATIC, GLFW, "glfwGetKey", "(JI)I")
                && code.get(base + 9).getOpcode() == ICONST_1
                && jumpTo(code.get(base + 10), IF_ICMPNE, code.get(base + 13))
                && code.get(base + 11).getOpcode() == ICONST_1
                && jumpTo(code.get(base + 12), GOTO, code.get(base + 14))
                && code.get(base + 13).getOpcode() == ICONST_0
                && code.get(base + 14).getOpcode() == IRETURN
                && var(code.get(base + 15), ILOAD, 1)
                && intInsn(code.get(base + 16), BIPUSH, 100)
                && code.get(base + 17).getOpcode() == IADD
                && var(code.get(base + 18), ISTORE, 4)
                && var(code.get(base + 19), ILOAD, 4)
                && jumpTo(code.get(base + 20), IFLT, code.get(base + 28))
                && var(code.get(base + 21), LLOAD, 2)
                && var(code.get(base + 22), ILOAD, 4)
                && call(code.get(base + 23), INVOKESTATIC, GLFW, "glfwGetMouseButton", "(JI)I")
                && code.get(base + 24).getOpcode() == ICONST_1
                && jumpTo(code.get(base + 25), IF_ICMPNE, code.get(base + 28))
                && code.get(base + 26).getOpcode() == ICONST_1
                && jumpTo(code.get(base + 27), GOTO, code.get(base + 29))
                && code.get(base + 28).getOpcode() == ICONST_0
                && code.get(base + 29).getOpcode() == IRETURN;
    }

    private static AbstractInsnNode firstCode(AbstractInsnNode node) {
        while (node != null && node.getOpcode() < 0) {
            node = node.getNext();
        }
        return node;
    }

    private static boolean var(AbstractInsnNode node, int opcode, int local) {
        return node instanceof VarInsnNode v && v.getOpcode() == opcode && v.var == local;
    }

    private static boolean intInsn(AbstractInsnNode node, int opcode, int operand) {
        return node instanceof IntInsnNode i && i.getOpcode() == opcode && i.operand == operand;
    }

    private static boolean jumpTo(AbstractInsnNode node, int opcode, AbstractInsnNode target) {
        return node instanceof JumpInsnNode j && j.getOpcode() == opcode && firstCode(j.label) == target;
    }

    private static boolean call(AbstractInsnNode node, int opcode, String owner, String name, String desc) {
        return node instanceof MethodInsnNode m && m.getOpcode() == opcode && !m.itf
                && m.owner.equals(owner) && m.name.equals(name) && m.desc.equals(desc);
    }

    private static boolean field(AbstractInsnNode node, int opcode, String owner, String name, String desc) {
        return node instanceof FieldInsnNode f && f.getOpcode() == opcode
                && f.owner.equals(owner) && f.name.equals(name) && f.desc.equals(desc);
    }

    private static void require(boolean condition, String detail) {
        if (!condition) {
            throw new IllegalStateException("ReForging unknown keyDown guard: " + detail);
        }
    }
}
