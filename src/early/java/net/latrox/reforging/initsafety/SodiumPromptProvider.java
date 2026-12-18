package net.latrox.reforging.initsafety;

import java.util.Arrays;
import java.util.List;
import java.util.Set;
import net.neoforged.neoforgespi.transformation.*;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;

/** Makes Sodium's widget enumeration valid before its prompt has been initialized. */
public final class SodiumPromptProvider implements ClassProcessorProvider {
    public static final String TARGET = "net/caffeinemc/mods/sodium/client/gui/prompt/ScreenPrompt";
    private static final String WIDGET = "Lnet/caffeinemc/mods/sodium/client/gui/widgets/FlatButtonWidget;";

    @Override public void createProcessors(Context context, Collector collector) {
        collector.add(new PromptProcessor());
    }

    public static final class PromptProcessor implements ClassProcessor {
        @Override public ProcessorName name() { return new ProcessorName("reforging", "sodium_prompt_before_init"); }
        @Override public Set<ProcessorName> runsBefore() { return Set.of(ClassProcessorIds.MIXIN); }
        @Override public boolean handlesClass(SelectionContext context) {
            return !context.empty() && TARGET.equals(context.type().getInternalName());
        }
        @Override public ComputeFlags processClass(TransformationContext context) {
            boolean changed = rewrite(context.node());
            context.audit(changed ? "Expose no prompt widgets until both buttons are initialized"
                                  : "Sodium prompt enumeration already has the initialization guard");
            return ComputeFlags.COMPUTE_FRAMES;
        }
    }

    public static boolean rewrite(ClassNode node) {
        require(TARGET.equals(node.name), "unexpected class");
        for (String name : List.of("actionButton", "closeButton")) {
            require(node.fields.stream().filter(f -> f.name.equals(name) && f.desc.equals(WIDGET)
                    && (f.access & Opcodes.ACC_STATIC) == 0).count() == 1, "changed button field " + name);
        }
        MethodNode init = unique(node, "init", "()V");
        for (String name : List.of("actionButton", "closeButton")) {
            require(Arrays.stream(init.instructions.toArray()).filter(i -> field(i, Opcodes.PUTFIELD, name)).count() == 1,
                    "changed button initialization " + name);
        }
        MethodNode method = unique(node, "getWidgets", "()Ljava/util/List;");
        require((method.access & (Opcodes.ACC_STATIC | Opcodes.ACC_ABSTRACT | Opcodes.ACC_NATIVE)) == 0
                && method.tryCatchBlocks.isEmpty(), "changed widget method control flow");
        List<AbstractInsnNode> code = Arrays.stream(method.instructions.toArray()).filter(i -> i.getOpcode() >= 0).toList();
        if (code.size() == 14) {
            require(loadThis(code.get(0)) && field(code.get(1), Opcodes.GETFIELD, "actionButton")
                    && nullBranch(code.get(2), code.get(12)) && loadThis(code.get(3))
                    && field(code.get(4), Opcodes.GETFIELD, "closeButton") && nullBranch(code.get(5), code.get(12))
                    && original(code.subList(6, 12)) && emptyList(code.get(12))
                    && code.get(13).getOpcode() == Opcodes.ARETURN, "changed existing initialization guard");
            return false;
        }
        require(original(code), "changed widget list construction; review Sodium update");
        LabelNode empty = new LabelNode();
        InsnList guard = new InsnList();
        for (String name : List.of("actionButton", "closeButton")) {
            guard.add(new VarInsnNode(Opcodes.ALOAD, 0));
            guard.add(new FieldInsnNode(Opcodes.GETFIELD, TARGET, name, WIDGET));
            guard.add(new JumpInsnNode(Opcodes.IFNULL, empty));
        }
        method.instructions.insertBefore(method.instructions.getFirst(), guard);
        method.instructions.add(empty);
        method.instructions.add(new MethodInsnNode(Opcodes.INVOKESTATIC, "java/util/List", "of", "()Ljava/util/List;", true));
        method.instructions.add(new InsnNode(Opcodes.ARETURN));
        return true;
    }

    private static boolean original(List<AbstractInsnNode> code) {
        return code.size() == 6 && loadThis(code.get(0)) && field(code.get(1), Opcodes.GETFIELD, "actionButton")
                && loadThis(code.get(2)) && field(code.get(3), Opcodes.GETFIELD, "closeButton")
                && code.get(4) instanceof MethodInsnNode call && call.getOpcode() == Opcodes.INVOKESTATIC
                && call.itf && call.owner.equals("java/util/List") && call.name.equals("of")
                && call.desc.equals("(Ljava/lang/Object;Ljava/lang/Object;)Ljava/util/List;")
                && code.get(5).getOpcode() == Opcodes.ARETURN;
    }
    private static boolean emptyList(AbstractInsnNode node) {
        return node instanceof MethodInsnNode call && call.getOpcode() == Opcodes.INVOKESTATIC && call.itf
                && call.owner.equals("java/util/List") && call.name.equals("of") && call.desc.equals("()Ljava/util/List;");
    }
    private static boolean loadThis(AbstractInsnNode node) {
        return node instanceof VarInsnNode load && load.getOpcode() == Opcodes.ALOAD && load.var == 0;
    }
    private static boolean field(AbstractInsnNode node, int opcode, String name) {
        return node instanceof FieldInsnNode field && field.getOpcode() == opcode && field.owner.equals(TARGET)
                && field.name.equals(name) && field.desc.equals(WIDGET);
    }
    private static boolean nullBranch(AbstractInsnNode node, AbstractInsnNode target) {
        if (!(node instanceof JumpInsnNode jump) || jump.getOpcode() != Opcodes.IFNULL) return false;
        AbstractInsnNode next = jump.label;
        while (next != null && next.getOpcode() < 0) next = next.getNext();
        return next == target;
    }
    private static MethodNode unique(ClassNode node, String name, String desc) {
        var methods = node.methods.stream().filter(m -> m.name.equals(name) && m.desc.equals(desc)).toList();
        require(methods.size() == 1, "missing or ambiguous " + name);
        return methods.getFirst();
    }
    private static void require(boolean condition, String detail) {
        if (!condition) throw new IllegalStateException("ReForging Sodium prompt initialization: " + detail);
    }
}
