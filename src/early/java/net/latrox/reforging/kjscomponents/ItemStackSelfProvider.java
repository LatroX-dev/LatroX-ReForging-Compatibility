package net.latrox.reforging.kjscomponents;

import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.neoforged.neoforgespi.transformation.*;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.*;

/** Resolves the reviewed ItemStack covariant-default diamond with concrete self bridges. */
public final class ItemStackSelfProvider implements ClassProcessorProvider, Opcodes {
    public static final String TARGET = "dev/latvian/mods/kubejs/core/mixin/ItemStackMixin";
    public static final String STACK_API = "dev/latvian/mods/kubejs/core/ItemStackKJS";
    public static final String HOLDER_API = "dev/latvian/mods/kubejs/core/MutableDataComponentHolderKJS";
    public static final String HOLDER_MIXIN = "dev/latvian/mods/kubejs/core/mixin/MutableDataComponentHolderMixin";
    public static final String STACK = "net/minecraft/world/item/ItemStack";
    public static final String HOLDER = "net/neoforged/neoforge/common/MutableDataComponentHolder";
    public static final String STACK_DESC = "()L" + STACK + ";";
    public static final String HOLDER_DESC = "()L" + HOLDER + ";";
    public static final Map<String, String> HASHES = Map.of(
        TARGET, "31d9bc7eb97395e5c01833be6fd5b71ba9af8d2486d73b66bd952a628a0c31b4",
        STACK_API, "5189fa70f6285fa9471aead829f266c5ec1ead0ab34689db0179f434196e1a05",
        HOLDER_API, "995a8c138d08a1f8d59c38e07ecbc697b4beb4740c75027cebbac32a3db9faa8",
        HOLDER_MIXIN, "a4764cb1bc23c2d252a1217085c748756383fc6eeff59aeff5d5c574ef9d0889");

    @Override public void createProcessors(Context context, Collector collector) { collector.add(new Processor()); }
    public static final class Processor implements ClassProcessor {
        @Override public ProcessorName name() { return new ProcessorName("reforging", "kubejs_itemstack_self"); }
        @Override public Set<ProcessorName> runsBefore() { return Set.of(ClassProcessorIds.MIXIN); }
        @Override public boolean handlesClass(SelectionContext context) {
            return !context.empty() && HASHES.containsKey(context.type().getInternalName());
        }
        @Override public ComputeFlags processClass(TransformationContext context) {
            verify(context.node().name, context.initialSha256());
            if (!TARGET.equals(context.node().name)) {
                verifyRelated(context.node());
                return ComputeFlags.NO_REWRITE;
            }
            rewrite(context.node());
            context.audit("Added concrete ItemStack self bridges for the reviewed KubeJS default-method conflict; original archive unchanged");
            org.slf4j.LoggerFactory.getLogger("ReForgingKubeJSComponents").info(
                "[REFORGING] Applied guarded KubeJS ItemStack component self bridges");
            return ComputeFlags.COMPUTE_MAXS;
        }
    }
    private static void require(boolean ok, String reason) { if (!ok) throw new IllegalStateException(reason); }
    public static void verify(String name, byte[] hash) {
        require(HASHES.containsKey(name) && HASHES.get(name).equals(HexFormat.of().formatHex(hash)),
            "ReForging ItemStack component compatibility requires review after a KubeJS class update: " + name);
    }
    private static MethodNode self(ClassNode node, String desc) {
        var methods = node.methods.stream().filter(m -> m.name.equals("kjs$self") && m.desc.equals(desc)).toList();
        require(methods.size() == 1, "Expected unique reviewed KubeJS self descriptor");
        MethodNode method = methods.getFirst();
        require((method.access & (ACC_PUBLIC | ACC_STATIC | ACC_ABSTRACT | ACC_NATIVE)) == ACC_PUBLIC,
            "Expected concrete public KubeJS default method");
        return method;
    }
    public static void verifyRelated(ClassNode node) {
        require(HASHES.containsKey(node.name) && !TARGET.equals(node.name), "Unknown related KubeJS interface");
        require((node.access & (ACC_PUBLIC | ACC_INTERFACE | ACC_ABSTRACT)) == (ACC_PUBLIC | ACC_INTERFACE | ACC_ABSTRACT)
            && "java/lang/Object".equals(node.superName), "Unexpected KubeJS interface hierarchy");
        self(node, HOLDER_DESC);
        if (STACK_API.equals(node.name)) {
            require(node.interfaces.contains(HOLDER_API), "ItemStack API no longer extends mutable-holder API");
            self(node, STACK_DESC);
        } else if (HOLDER_MIXIN.equals(node.name)) {
            require(node.interfaces.equals(List.of(HOLDER_API)), "Mutable-holder mixin hierarchy changed");
            requireMixinTarget(node, HOLDER);
        }
    }
    private static void requireMixinTarget(ClassNode node, String target) {
        require(node.invisibleAnnotations != null, "Missing original Mixin annotation");
        var annotations = node.invisibleAnnotations.stream().filter(a -> a.desc.equals("Lorg/spongepowered/asm/mixin/Mixin;")).toList();
        require(annotations.size() == 1, "Expected one original Mixin target");
        var values = annotations.getFirst().values;
        require(values != null && values.size() == 2 && values.get(0).equals("value")
            && values.get(1) instanceof List<?> types && types.equals(List.of(Type.getObjectType(target))),
            "Unexpected original Mixin target/options");
    }
    public static void rewrite(ClassNode node) {
        require(TARGET.equals(node.name) && "java/lang/Object".equals(node.superName)
            && node.interfaces.equals(List.of(STACK_API)), "Unexpected ItemStack mixin hierarchy");
        require((node.access & (ACC_PUBLIC | ACC_ABSTRACT | ACC_INTERFACE)) == (ACC_PUBLIC | ACC_ABSTRACT),
            "Unexpected ItemStack mixin access");
        requireMixinTarget(node, STACK);
        require(node.methods.stream().noneMatch(m -> m.name.equals("kjs$self")), "ItemStack self already declared; review/remove compatibility fix");
        MethodNode concrete = new MethodNode(ACC_PUBLIC, "kjs$self", STACK_DESC, null, null);
        concrete.visibleAnnotations = new ArrayList<>(List.of(new AnnotationNode("Ldev/latvian/mods/rhino/util/HideFromJS;")));
        concrete.instructions.add(new VarInsnNode(ALOAD, 0));
        concrete.instructions.add(new TypeInsnNode(CHECKCAST, STACK));
        concrete.instructions.add(new InsnNode(ARETURN));
        concrete.maxLocals = 1; concrete.maxStack = 1;
        MethodNode bridge = new MethodNode(ACC_PUBLIC | ACC_BRIDGE | ACC_SYNTHETIC, "kjs$self", HOLDER_DESC, null, null);
        bridge.visibleAnnotations = new ArrayList<>(List.of(new AnnotationNode("Ldev/latvian/mods/rhino/util/HideFromJS;")));
        bridge.instructions.add(new VarInsnNode(ALOAD, 0));
        bridge.instructions.add(new MethodInsnNode(INVOKEVIRTUAL, TARGET, "kjs$self", STACK_DESC, false));
        bridge.instructions.add(new InsnNode(ARETURN));
        bridge.maxLocals = 1; bridge.maxStack = 1;
        node.methods.add(concrete);
        node.methods.add(bridge);
    }
}
