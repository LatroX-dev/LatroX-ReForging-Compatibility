package net.latrox.reforging.cellmodelreload;

import java.util.HexFormat;
import java.util.Set;
import net.neoforged.neoforgespi.transformation.ClassProcessor;
import net.neoforged.neoforgespi.transformation.ClassProcessorIds;
import net.neoforged.neoforgespi.transformation.ClassProcessorProvider;
import net.neoforged.neoforgespi.transformation.ProcessorName;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;

/** Keeps one reviewed Bridge registration idempotent without changing reload-local model registration. */
public final class CellModelReloadProvider implements ClassProcessorProvider {
    @Override public void createProcessors(Context context, Collector collector) { collector.add(new Processor()); }
    public static final class Processor implements ClassProcessor {
        public static final String TARGET = "net/unfamily/repae2bridge/client/ModClientSetup";
        public static final String EXPECTED_SHA256 = "358d3cf2a7e09387eb12e2a7135af5e1f746eb1abec30cc0758fce0d95d00fe6";
        public static final String NATIVE_SHA256 = "3e0271c78e5fbac721e02d850c95185309a6775e3170d1698a760411bf846581";
        public static final String HELPER = "net/latrox/reforging/cellmodelreload/CellModelReloadCompat";
        public static final String API = "appeng/api/client/StorageCellModels";
        public static final String REGISTER_DESC = "(Lnet/minecraft/world/level/ItemLike;Lnet/minecraft/resources/Identifier;)V";
        private static final String METHOD_DESC = "(Lnet/neoforged/neoforge/client/event/ModelEvent$RegisterStandalone;Lnet/minecraft/world/item/Item;Ljava/lang/String;)V";
        @Override public ProcessorName name() { return new ProcessorName("reforging", "replication_cell_model_reload"); }
        @Override public Set<ProcessorName> runsBefore() { return Set.of(ClassProcessorIds.MIXIN); }
        @Override public boolean handlesClass(SelectionContext context) { return !context.empty() && TARGET.equals(context.type().getInternalName()); }
        @Override public ComputeFlags processClass(TransformationContext context) {
            String hash = HexFormat.of().formatHex(context.initialSha256());
            if (NATIVE_SHA256.equals(hash)) {
                verifyNative(context.node());
                context.audit("Verified native Replication AE2 Bridge 3.2.0.2.3 idempotent cell-model registration; no compatibility rewrite needed");
                return ComputeFlags.NO_REWRITE;
            }
            require(EXPECTED_SHA256.equals(hash), "Changed Bridge client setup requires review: " + hash);
            rewrite(context.node());
            context.audit("Made the reviewed Bridge global cell-model registration idempotent; reload-local standalone registrations remain native");
            return ComputeFlags.SIMPLE_REWRITE;
        }
        public static void verifyNative(ClassNode node) {
            require(TARGET.equals(node.name), "Unexpected Bridge client setup class");
            int methods = 0, modelMapLookups = 0, containsChecks = 0, guardBranches = 0, registrations = 0, lookups = 0, eventRegistrations = 0;
            for (var method : node.methods) if (method.name.equals("registerDriveCell")) {
                require(method.desc.equals(METHOD_DESC) && method.access == (Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC), "Unexpected native registerDriveCell method");
                methods++;
                for (var instruction : method.instructions) {
                    if (instruction instanceof MethodInsnNode call) {
                        if (API.equals(call.owner) && call.name.equals("models") && "()Ljava/util/Map;".equals(call.desc)) modelMapLookups++;
                        if ("java/util/Map".equals(call.owner) && call.name.equals("containsKey") && "(Ljava/lang/Object;)Z".equals(call.desc)) {
                            containsChecks++;
                            if (instruction.getNext() instanceof JumpInsnNode jump && jump.getOpcode() == Opcodes.IFNE) guardBranches++;
                        }
                        if (API.equals(call.owner) && call.name.equals("registerModel") && REGISTER_DESC.equals(call.desc)) registrations++;
                        if (API.equals(call.owner) && call.name.equals("standaloneModel")) lookups++;
                        if (call.owner.equals("net/neoforged/neoforge/client/event/ModelEvent$RegisterStandalone") && call.name.equals("register")) eventRegistrations++;
                    }
                }
            }
            require(methods == 1 && modelMapLookups == 1 && containsChecks == 1 && guardBranches == 1
                && registrations == 1 && lookups == 1 && eventRegistrations == 1,
                "Unexpected native idempotent Bridge cell-model registration body");
        }
        public static void rewrite(ClassNode node) {
            require(TARGET.equals(node.name), "Unexpected Bridge client setup class");
            int methods = 0, registrations = 0, lookups = 0, eventRegistrations = 0;
            MethodInsnNode selected = null;
            for (var method : node.methods) if (method.name.equals("registerDriveCell")) {
                require(method.desc.equals(METHOD_DESC) && method.access == (Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC), "Unexpected registerDriveCell method");
                methods++;
                for (var instruction : method.instructions) if (instruction instanceof MethodInsnNode call) {
                    if (API.equals(call.owner) && call.name.equals("registerModel")) {
                        require(call.getOpcode() == Opcodes.INVOKESTATIC && !call.itf && REGISTER_DESC.equals(call.desc), "Unexpected AE2 registration call");
                        selected = call; registrations++;
                    }
                    if (API.equals(call.owner) && call.name.equals("standaloneModel")) lookups++;
                    if (call.owner.equals("net/neoforged/neoforge/client/event/ModelEvent$RegisterStandalone") && call.name.equals("register")) eventRegistrations++;
                }
            }
            require(methods == 1 && registrations == 1 && lookups == 1 && eventRegistrations == 1, "Expected one global registration and native reload-local registration");
            selected.owner = HELPER;
        }
        private static void require(boolean ok, String message) { if (!ok) throw new IllegalStateException("ReForging Bridge cell-model reload: " + message); }
    }
}
