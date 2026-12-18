package net.latrox.reforging.ae2curios;

import java.util.Set;
import net.neoforged.neoforgespi.transformation.ClassProcessor;
import net.neoforged.neoforgespi.transformation.ClassProcessorIds;
import net.neoforged.neoforgespi.transformation.ClassProcessorProvider;
import net.neoforged.neoforgespi.transformation.ProcessorName;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

/**
 * MIT-licensed compatibility processor restoring the legacy CuriosIntegration.ITEM_HANDLER
 * capability reference on AE2 26.1.15+ while keeping AE2's new live-stack CuriosAccess API intact.
 * Prevents NoSuchFieldError in AE2 addons (such as AE2 WCWT 0.0.2) without modifying any third-party JAR.
 */
public final class Ae2CuriosCompatProvider implements ClassProcessorProvider {
    @Override
    public void createProcessors(Context context, Collector collector) {
        collector.add(new Processor());
    }

    public static final class Processor implements ClassProcessor, Opcodes {
        public static final String TARGET = "appeng/integration/modules/curios/CuriosIntegration";
        private static final String FIELD_NAME = "ITEM_HANDLER";
        private static final String FIELD_DESC = "Lnet/neoforged/neoforge/capabilities/EntityCapability;";
        private static final String FIELD_SIG =
            "Lnet/neoforged/neoforge/capabilities/EntityCapability<"
            + "Lnet/neoforged/neoforge/transfer/ResourceHandler<"
            + "Lnet/neoforged/neoforge/transfer/item/ItemResource;>;Ljava/lang/Void;>;";
        private static final String GET_STACK_DESC =
            "(Lnet/minecraft/world/entity/player/Player;Ljava/lang/String;I)Lnet/minecraft/world/item/ItemStack;";
        private static final String FOR_EACH_DESC =
            "(Lnet/minecraft/world/entity/player/Player;Lappeng/integration/modules/curios/CuriosIntegration$StackVisitor;)V";

        @Override
        public ProcessorName name() {
            return new ProcessorName("reforging", "ae2_curios_item_handler_compat");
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
            if (!rewrite(context.node())) {
                return ComputeFlags.NO_REWRITE;
            }
            context.audit("Restored legacy CuriosIntegration.ITEM_HANDLER EntityCapability reference on AE2 26.1.15+ for addon compatibility");
            org.slf4j.LoggerFactory.getLogger("ReForgingAe2CuriosCompat").info(
                "[REFORGING] Restored CuriosIntegration.ITEM_HANDLER capability reference on AE2 for addon compatibility; original JAR unchanged.");
            return ComputeFlags.COMPUTE_MAXS;
        }

        /**
         * Returns false without modifying the class if ITEM_HANDLER already exists.
         * Fails closed unless CuriosIntegration matches AE2 26.1.15+'s refactored getStack/forEachStack contract.
         */
        public static boolean rewrite(ClassNode node) {
            if (!TARGET.equals(node.name)) {
                throw new IllegalStateException("Unexpected class for AE2 Curios compat: " + node.name);
            }
            for (FieldNode f : node.fields) {
                if (FIELD_NAME.equals(f.name)) {
                    if (!FIELD_DESC.equals(f.desc)) {
                        throw new IllegalStateException("Unexpected existing ITEM_HANDLER descriptor: " + f.desc);
                    }
                    return false;
                }
            }

            boolean hasGetStack = false;
            boolean hasForEach = false;
            MethodNode clinit = null;
            for (MethodNode m : node.methods) {
                if ("getStack".equals(m.name) && GET_STACK_DESC.equals(m.desc)) {
                    hasGetStack = true;
                } else if ("forEachStack".equals(m.name) && FOR_EACH_DESC.equals(m.desc)) {
                    hasForEach = true;
                } else if ("<clinit>".equals(m.name) && "()V".equals(m.desc)) {
                    clinit = m;
                }
            }
            if (!hasGetStack || !hasForEach) {
                throw new IllegalStateException(
                    "Unexpected AE2 CuriosIntegration contract (hasGetStack=" + hasGetStack
                        + ", hasForEach=" + hasForEach + "); refusing blind rewrite.");
            }

            node.fields.add(new FieldNode(
                ACC_PUBLIC | ACC_STATIC | ACC_FINAL,
                FIELD_NAME,
                FIELD_DESC,
                FIELD_SIG,
                null
            ));

            InsnList init = new InsnList();
            init.add(new LdcInsnNode("curios"));
            init.add(new LdcInsnNode("item_handler"));
            init.add(new MethodInsnNode(
                INVOKESTATIC,
                "net/minecraft/resources/Identifier",
                "fromNamespaceAndPath",
                "(Ljava/lang/String;Ljava/lang/String;)Lnet/minecraft/resources/Identifier;",
                false
            ));
            init.add(new MethodInsnNode(
                INVOKESTATIC,
                "net/neoforged/neoforge/transfer/ResourceHandler",
                "asClass",
                "()Ljava/lang/Class;",
                true
            ));
            init.add(new MethodInsnNode(
                INVOKESTATIC,
                "net/neoforged/neoforge/capabilities/EntityCapability",
                "createVoid",
                "(Lnet/minecraft/resources/Identifier;Ljava/lang/Class;)Lnet/neoforged/neoforge/capabilities/EntityCapability;",
                false
            ));
            init.add(new FieldInsnNode(PUTSTATIC, TARGET, FIELD_NAME, FIELD_DESC));

            if (clinit == null) {
                clinit = new MethodNode(ACC_STATIC, "<clinit>", "()V", null, null);
                clinit.instructions.add(init);
                clinit.instructions.add(new InsnNode(RETURN));
                node.methods.add(clinit);
            } else {
                AbstractInsnNode ret = null;
                int returnCount = 0;
                for (AbstractInsnNode insn = clinit.instructions.getFirst(); insn != null; insn = insn.getNext()) {
                    if (insn.getOpcode() == RETURN) {
                        ret = insn;
                        returnCount++;
                    }
                }
                if (ret == null || returnCount != 1) {
                    throw new IllegalStateException("Unexpected <clinit> return count in " + TARGET + ": " + returnCount);
                }
                clinit.instructions.insertBefore(ret, init);
            }
            return true;
        }
    }
}
