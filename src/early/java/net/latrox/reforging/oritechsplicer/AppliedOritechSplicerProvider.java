package net.latrox.reforging.oritechsplicer;

import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import net.neoforged.neoforgespi.transformation.*;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;

/** Verifies native Applied Oritech 1.0.7fix / 1.0.9 splicer mixins or rewrites legacy 1.0.7 redirects. */
public final class AppliedOritechSplicerProvider implements ClassProcessorProvider, Opcodes {
    public static final String TARGET = "com/java/beipuo/applied_oritech/mixin/AddonSplicerBlockEntityMixin";
    public static final String NATIVE_OPERATION_TARGET = "com/java/beipuo/applied_oritech/mixin/MachineAddonSplicerOperationMixin";
    public static final String HASH = "613b0ff286f1bd3b3f4df4be08f70bea6be7a89e8c5388a903d2c21f8d10011c";
    public static final String NATIVE_HASH = "26771c178038e25e041d4ae705957f1cebcf9f698c1e067ab134a5b3acb304d7";
    public static final String NATIVE_109_HASH = "ccfcdef1d7aeb1a7cca590c2f44e18f9e42e3a1a06a40769efbedc27ed8abff6";
    public static final String NATIVE_OPERATION_HASH = "857a3c374ec46ecabda9e05ff9f075001be62ea0d37072b63de092823a922807";
    public static final String NATIVE_OPERATION_109_HASH = "d127e10b0e51cd7e313e63ebd4d6fd6d79c849c56633d15591afc1fbf2ae9091";
    public static final String HELPER = "net/latrox/reforging/oritechsplicer/AppliedOritechSplicerCompat";

    private static final String REDIRECT_DESC = "Lorg/spongepowered/asm/mixin/injection/Redirect;";
    private static final String WRAP_OP_DESC = "Lcom/llamalad7/mixinextras/injector/wrapoperation/WrapOperation;";
    private static final String CONSUME_REDIRECT_METHOD_DESC =
            "(Lrearth/oritech/api/splicer/SplicerOperation;Lnet/minecraft/server/level/ServerLevel;)Lnet/minecraft/world/item/ItemStack;";
    private static final String CONSUME_WRAP_METHOD_DESC =
            "(Lrearth/oritech/api/splicer/SplicerOperation;Lnet/minecraft/server/level/ServerLevel;Lcom/llamalad7/mixinextras/injector/wrapoperation/Operation;)Lnet/minecraft/world/item/ItemStack;";
    private static final String DROP_REDIRECT_METHOD_DESC =
            "(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)Z";
    private static final String DROP_WRAP_METHOD_DESC =
            "(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;ILcom/llamalad7/mixinextras/injector/wrapoperation/Operation;)Z";

    @Override
    public void createProcessors(Context context, Collector collector) {
        collector.add(new Processor());
    }

    public static final class Processor implements ClassProcessor {
        @Override
        public ProcessorName name() {
            return new ProcessorName("reforging", "applied_oritech_splicer_api");
        }

        @Override
        public Set<ProcessorName> runsBefore() {
            return Set.of(ClassProcessorIds.MIXIN);
        }

        @Override
        public boolean handlesClass(SelectionContext context) {
            if (context.empty()) return false;
            String internal = context.type().getInternalName();
            return TARGET.equals(internal) || NATIVE_OPERATION_TARGET.equals(internal);
        }

        @Override
        public ComputeFlags processClass(TransformationContext context) {
            String hash = HexFormat.of().formatHex(context.initialSha256());
            if (NATIVE_OPERATION_TARGET.equals(context.node().name)) {
                boolean wrapOperation;
                if (NATIVE_OPERATION_109_HASH.equals(hash)) {
                    wrapOperation = true;
                } else if (NATIVE_OPERATION_HASH.equals(hash)) {
                    wrapOperation = false;
                } else {
                    throw new IllegalStateException(
                            "ReForging Oritech splicer compatibility: Applied Oritech native splicer operation mixin requires upstream review: " + hash);
                }
                verifyNativeOperation(context.node(), wrapOperation);
                context.audit("Verified native Applied Oritech ME addon drop mixin; no compatibility rewrite needed");
                return ComputeFlags.NO_REWRITE;
            }
            if (NATIVE_109_HASH.equals(hash) || NATIVE_HASH.equals(hash)) {
                verifyNative(context.node(), NATIVE_109_HASH.equals(hash));
                context.audit("Verified native Applied Oritech SplicerOperation consumption scope; no compatibility rewrite needed");
                return ComputeFlags.NO_REWRITE;
            }
            require(HASH.equals(hash), "Applied Oritech splicer mixin requires upstream review: " + hash);
            rewrite(context.node());
            context.audit("Use the reviewed Oritech exp13 Splicer API; preserve Applied Oritech consumption scope without obsolete redirects");
            return ComputeFlags.SIMPLE_REWRITE;
        }
    }

    public static void verifyNative(ClassNode node, boolean wrapOperation) {
        require(TARGET.equals(node.name), "Unexpected splicer mixin target");
        require(node.interfaces.contains("com/java/beipuo/applied_oritech/machine/AddonConsumption"),
                "Native consumption marker interface changed");
        require(node.fields.stream()
                .filter(f -> f.name.equals("appliedOritech$consumingAddons") && f.desc.equals("Z") && (f.access & ACC_PRIVATE) != 0)
                .count() == 1,
                "Native consumption flag field changed");
        require(node.methods.size() == 3, "Unexpected native splicer mixin method count");
        MethodNode getter = null;
        MethodNode wrapper = null;
        String expectedDesc = wrapOperation ? CONSUME_WRAP_METHOD_DESC : CONSUME_REDIRECT_METHOD_DESC;
        for (var method : node.methods) {
            if (method.name.equals("appliedOritech$isConsumingAddons")) {
                require(getter == null && method.desc.equals("()Z") && method.access == ACC_PUBLIC,
                        "Native consumption getter changed");
                getter = method;
            } else if (method.name.equals("appliedOritech$consumeAddons")) {
                require(wrapper == null && method.desc.equals(expectedDesc) && method.access == ACC_PRIVATE,
                        "Native consumeAddons wrapper shape changed");
                wrapper = method;
            } else {
                require(method.name.equals("<init>") && method.desc.equals("()V"),
                        "Unexpected native splicer mixin method: " + method.name);
            }
        }
        require(getter != null && wrapper != null, "Missing native splicer consumption methods");
        int getterReads = 0;
        for (var ins : getter.instructions) {
            if (ins instanceof FieldInsnNode f && f.getOpcode() == GETFIELD && f.owner.equals(TARGET)
                    && f.name.equals("appliedOritech$consumingAddons") && f.desc.equals("Z")) {
                getterReads++;
            }
        }
        require(getterReads == 1, "Native consumption getter no longer reads its flag");
        verifyInjectionAnnotation(wrapper, wrapOperation, "doShrink",
                "Lrearth/oritech/api/splicer/SplicerOperation;execute(Lnet/minecraft/server/level/ServerLevel;)Lnet/minecraft/world/item/ItemStack;");
        require(!wrapper.tryCatchBlocks.isEmpty(), "Native consumeAddons must restore consumption flag in finally block");
        int delegates = 0;
        int writes = 0;
        for (var ins : wrapper.instructions) {
            if (ins instanceof MethodInsnNode call) {
                boolean matchesDelegate = wrapOperation
                        ? (call.owner.equals("com/llamalad7/mixinextras/injector/wrapoperation/Operation") && call.name.equals("call"))
                        : (call.owner.equals("rearth/oritech/api/splicer/SplicerOperation") && call.name.equals("execute"));
                if (matchesDelegate) delegates++;
            }
            if (ins instanceof FieldInsnNode f && f.getOpcode() == PUTFIELD && f.owner.equals(TARGET)
                    && f.name.equals("appliedOritech$consumingAddons") && f.desc.equals("Z")) {
                writes++;
            }
        }
        require(delegates == 1 && writes >= 2, "Native consumeAddons delegation or scope restoration changed");
    }

    public static void verifyNativeOperation(ClassNode node, boolean wrapOperation) {
        require(NATIVE_OPERATION_TARGET.equals(node.name), "Unexpected splicer operation mixin target");
        require(node.invisibleAnnotations != null && node.invisibleAnnotations.size() == 1,
                "Missing Mixin annotation on MachineAddonSplicerOperationMixin");
        AnnotationNode mixin = node.invisibleAnnotations.get(0);
        require("Lorg/spongepowered/asm/mixin/Mixin;".equals(mixin.desc)
                && List.of("rearth.oritech.block.behavior.MachineAddonSplicerBehavior$AddonOperation").equals(value(mixin, "targets")),
                "Unexpected Mixin target on MachineAddonSplicerOperationMixin");
        require(node.methods.size() == 2, "Unexpected MachineAddonSplicerOperationMixin method count");
        MethodNode drop = node.methods.stream().filter(m -> m.name.equals("appliedOritech$dropMEAddon")).findFirst().orElse(null);
        String expectedDesc = wrapOperation ? DROP_WRAP_METHOD_DESC : DROP_REDIRECT_METHOD_DESC;
        require(drop != null && drop.desc.equals(expectedDesc) && drop.access == ACC_PRIVATE,
                "Unexpected appliedOritech$dropMEAddon method shape");
        verifyInjectionAnnotation(drop, wrapOperation, "execute",
                "Lnet/minecraft/server/level/ServerLevel;setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)Z");
        int dropCalls = 0;
        int delegates = 0;
        int meChecks = 0;
        for (var ins : drop.instructions) {
            if (ins instanceof TypeInsnNode t && t.getOpcode() == INSTANCEOF
                    && t.desc.equals("com/java/beipuo/applied_oritech/blockentity/MEAddonBlockEntity")) {
                meChecks++;
            }
            if (ins instanceof MethodInsnNode call) {
                if (call.owner.equals("net/minecraft/world/level/block/Block") && call.name.equals("dropResources")
                        && call.desc.equals("(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/LevelAccessor;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/entity/BlockEntity;)V")) {
                    dropCalls++;
                }
                boolean matchesDelegate = wrapOperation
                        ? (call.owner.equals("com/llamalad7/mixinextras/injector/wrapoperation/Operation") && call.name.equals("call"))
                        : (call.owner.equals("net/minecraft/server/level/ServerLevel") && call.name.equals("setBlock")
                                && call.desc.equals("(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)Z"));
                if (matchesDelegate) delegates++;
            }
        }
        require(meChecks == 1 && dropCalls == 1 && delegates == 1, "Unexpected native ME addon drop instructions");
    }

    private static void verifyInjectionAnnotation(MethodNode method, boolean wrapOperation, String selector, String target) {
        require(method.visibleAnnotations != null && method.visibleAnnotations.size() == 1,
                "Unexpected injector annotations on " + method.name);
        AnnotationNode injector = method.visibleAnnotations.get(0);
        String expectedAnn = wrapOperation ? WRAP_OP_DESC : REDIRECT_DESC;
        require(expectedAnn.equals(injector.desc), "Unexpected annotation type on " + method.name + ": " + injector.desc);
        require(List.of(selector).equals(value(injector, "method")), "Unexpected injector selector on " + method.name);
        Object atObj = value(injector, "at");
        AnnotationNode point;
        if (wrapOperation) {
            require(atObj instanceof List<?> list && list.size() == 1 && list.get(0) instanceof AnnotationNode,
                    "Unexpected WrapOperation At list on " + method.name);
            point = (AnnotationNode) ((List<?>) atObj).get(0);
        } else {
            require(atObj instanceof AnnotationNode, "Unexpected Redirect At annotation on " + method.name);
            point = (AnnotationNode) atObj;
        }
        require("Lorg/spongepowered/asm/mixin/injection/At;".equals(point.desc),
                "Unexpected At descriptor on " + method.name);
        require("INVOKE".equals(value(point, "value")) && target.equals(value(point, "target")),
                "Unexpected injector target on " + method.name);
    }

    private static Object value(AnnotationNode annotation, String key) {
        Object found = null;
        int count = 0;
        if (annotation.values != null) {
            for (int i = 0; i < annotation.values.size(); i += 2) {
                if (key.equals(annotation.values.get(i))) {
                    found = annotation.values.get(i + 1);
                    count++;
                }
            }
        }
        require(count == 1, "Missing or duplicate annotation value: " + key);
        return found;
    }

    public static void rewrite(ClassNode node) {
        require(TARGET.equals(node.name), "Unexpected splicer mixin target");
        require(node.interfaces.contains("com/java/beipuo/applied_oritech/machine/AddonConsumption"),
                "Consumption marker interface changed");
        MethodNode getter = null;
        int removed = 0;
        for (var iterator = node.methods.iterator(); iterator.hasNext(); ) {
            var method = iterator.next();
            if (method.name.equals("appliedOritech$isConsumingAddons")) {
                require(getter == null && method.desc.equals("()Z") && method.access == ACC_PUBLIC,
                        "Consumption getter changed");
                getter = method;
            } else if (method.name.equals("appliedOritech$snapshotAddons") || method.name.equals("appliedOritech$consumeAddon")) {
                String expected = method.name.endsWith("snapshotAddons")
                        ? "(Ljava/util/List;)Ljava/util/List;"
                        : "(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)Z";
                require(method.desc.equals(expected) && (method.access & ACC_PRIVATE) != 0,
                        "Legacy splicer redirect shape changed");
                require(method.visibleAnnotations != null
                        && method.visibleAnnotations.stream().filter(a -> a.desc.equals(REDIRECT_DESC)).count() == 1,
                        "Missing exact legacy Redirect annotation");
                iterator.remove();
                removed++;
            }
        }
        require(removed == 2 && getter != null, "Expected two obsolete redirects and one consumption getter");
        require(getter.instructions.size() > 0 && getter.instructions.iterator().hasNext(), "Empty original consumption getter");
        int fields = 0;
        for (var instruction : getter.instructions) {
            if (instruction instanceof FieldInsnNode field && field.owner.equals(TARGET)
                    && field.name.equals("appliedOritech$consumingAddons") && field.desc.equals("Z")) {
                fields++;
            }
        }
        require(fields == 1, "Original consumption getter no longer reads its reviewed flag");
        getter.instructions.clear();
        getter.tryCatchBlocks.clear();
        if (getter.localVariables != null) getter.localVariables.clear();
        getter.instructions.add(new VarInsnNode(ALOAD, 0));
        getter.instructions.add(new MethodInsnNode(INVOKESTATIC, HELPER, "isConsuming", "(Ljava/lang/Object;)Z", false));
        getter.instructions.add(new InsnNode(IRETURN));
        getter.maxStack = 1;
        getter.maxLocals = 1;
    }

    private static void require(boolean ok, String message) {
        if (!ok) throw new IllegalStateException("ReForging Oritech splicer compatibility: " + message);
    }
}
