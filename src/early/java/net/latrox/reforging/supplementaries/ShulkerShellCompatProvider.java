package net.latrox.reforging.supplementaries;

import java.util.ArrayList;
import java.util.Set;
import net.neoforged.neoforgespi.transformation.ClassProcessor;
import net.neoforged.neoforgespi.transformation.ClassProcessorIds;
import net.neoforged.neoforgespi.transformation.ClassProcessorProvider;
import net.neoforged.neoforgespi.transformation.ProcessorName;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;

/**
 * MIT-licensed compatibility processor preserving vanilla Shulker Shell components
 * when Supplementaries overrides Items.SHULKER_SHELL with ShulkerShellItem.
 * No third-party mod archive is modified; the constructor is rewritten in memory.
 */
public final class ShulkerShellCompatProvider implements ClassProcessorProvider {
    @Override
    public void createProcessors(Context context, Collector collector) {
        collector.add(new Processor());
    }

    public static final class Processor implements ClassProcessor, Opcodes {
        public static final String TARGET = "net/mehvahdjukaar/supplementaries/common/items/ShulkerShellItem";
        private static final String ITEM_CLASS = "net/minecraft/world/item/Item";
        private static final String CTOR_DESC = "(Lnet/minecraft/world/item/Item$Properties;)V";
        private static final String DATA_COMPONENTS = "net/minecraft/core/component/DataComponents";
        private static final String COMPONENT_TYPE_DESC = "Lnet/minecraft/core/component/DataComponentType;";

        @Override
        public ProcessorName name() {
            return new ProcessorName("reforging", "supplementaries_shulker_shell_compat");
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
            rewrite(context.node());
            context.audit("Restored vanilla default components on Supplementaries ShulkerShellItem for ReMatter synthesis compatibility");
            org.slf4j.LoggerFactory.getLogger("ReForgingSupplementariesCompat").info(
                "[REFORGING] Restored vanilla default components on Supplementaries ShulkerShellItem for ReMatter synthesis compatibility; original JAR unchanged.");
            return ComputeFlags.COMPUTE_MAXS;
        }

        /**
         * Fails closed unless the target is Supplementaries' ShulkerShellItem extending Item
         * and initializing DataComponents.EQUIPPABLE inside its (Item$Properties)V constructor.
         */
        public static void rewrite(ClassNode node) {
            if (!TARGET.equals(node.name)) {
                throw new IllegalStateException("Unexpected class for Supplementaries ShulkerShell compat: " + node.name);
            }
            if (!ITEM_CLASS.equals(node.superName)) {
                throw new IllegalStateException("Expected ShulkerShellItem superclass " + ITEM_CLASS + ", found " + node.superName);
            }

            MethodNode ctor = null;
            for (MethodNode method : node.methods) {
                if ("<init>".equals(method.name) && CTOR_DESC.equals(method.desc)) {
                    ctor = method;
                    break;
                }
            }
            if (ctor == null || ctor.instructions == null) {
                throw new IllegalStateException("Missing expected constructor " + CTOR_DESC + " on " + TARGET);
            }

            boolean hasEquippable = false;
            boolean hasSuperInit = false;
            for (AbstractInsnNode insn = ctor.instructions.getFirst(); insn != null; insn = insn.getNext()) {
                if (insn.getOpcode() == GETSTATIC && insn instanceof FieldInsnNode field) {
                    if (DATA_COMPONENTS.equals(field.owner)
                            && "EQUIPPABLE".equals(field.name)
                            && COMPONENT_TYPE_DESC.equals(field.desc)) {
                        hasEquippable = true;
                    }
                } else if (insn.getOpcode() == INVOKESPECIAL && insn instanceof MethodInsnNode call) {
                    if (ITEM_CLASS.equals(call.owner)
                            && "<init>".equals(call.name)
                            && CTOR_DESC.equals(call.desc)) {
                        hasSuperInit = true;
                    }
                }
            }
            if (!hasEquippable || !hasSuperInit) {
                throw new IllegalStateException(
                    "Unexpected Supplementaries ShulkerShellItem constructor contract (hasEquippable="
                        + hasEquippable + ", hasSuperInit=" + hasSuperInit + "); refusing blind rewrite.");
            }

            InsnList clean = new InsnList();
            clean.add(new VarInsnNode(ALOAD, 0));
            clean.add(new VarInsnNode(ALOAD, 1));
            clean.add(new MethodInsnNode(INVOKESPECIAL, ITEM_CLASS, "<init>", CTOR_DESC, false));
            clean.add(new InsnNode(RETURN));
            ctor.instructions = clean;
            ctor.tryCatchBlocks = new ArrayList<>();
            ctor.localVariables = null;
        }
    }
}
