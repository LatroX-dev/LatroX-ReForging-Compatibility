package net.latrox.reforging.traderleave.loader;

import java.util.HexFormat;
import java.util.Map;
import java.util.Set;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforgespi.transformation.*;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;

/** Restricts the original mod's request while reusing its UI, effects and Collective scheduler. */
public final class TraderLeaveProvider implements ClassProcessorProvider, Opcodes {
    private static final String PREFIX = "com/serilum/wanderingtradermayleave_common_neoforge/";
    private static final String CONTEXT = "com/natamus/collective_common_neoforge/implementations/networking/data/PacketContext";
    private static final String SIDE = "com/natamus/collective_common_neoforge/implementations/networking/data/Side";
    private static final String PACKET = PREFIX + "networking/packets/ToServerMakeWanderingTraderLeavePacket";
    private static final String EFFECT = PREFIX + "util/LeaveUtil", UI = PREFIX + "util/Util";
    private static final String GUARD = "net/latrox/reforging/traderleave/TraderLeaveGuard";
    private static final String CLIENT = "net/latrox/reforging/traderleave/TraderLeaveClient";
    private static final String PLAYER = "net/minecraft/server/level/ServerPlayer";
    private static final String ENTITY = "Lnet/minecraft/world/entity/Entity;";
    private static final String SCREEN = "Lnet/minecraft/client/gui/screens/inventory/MerchantScreen;";
    private static final String STACK = "Lnet/minecraft/world/item/ItemStack;";
    private static final String RUN = "Ljava/lang/Runnable;";
    private static final Map<String, String> HASHES = Map.of(
            PACKET, "04babb3f0826b5ce7a56941ad5b3b33b006399c87dc21551d9562972127ec1cb",
            EFFECT, "5210f9ee87137634924aa118de17eb7df475cfd2e18fd1d42e5b5c6b46933a32",
            UI, "4b4375b2be9a5db33247fa501362851be27a3f277d0377a952da08af3f9e8c56");

    @Override public void createProcessors(Context context, Collector collector) { collector.add(new Processor()); }
    private static final class Processor implements ClassProcessor {
        @Override public ProcessorName name() { return new ProcessorName("reforging", "trader_leave_scope"); }
        @Override public Set<ProcessorName> runsBefore() { return Set.of(ClassProcessorIds.MIXIN); }
        @Override public boolean handlesClass(SelectionContext context) {
            String name = context.type().getInternalName();
            if (context.empty() || !HASHES.containsKey(name)) return false;
            if (name.equals(UI) && !FMLEnvironment.getDist().isClient()) return false;
            return true;
        }
        @Override public ComputeFlags processClass(TransformationContext context) {
            ClassNode node = context.node();
            if (!HASHES.get(node.name).equals(HexFormat.of().formatHex(context.initialSha256()))) {
                if (!node.name.equals(PACKET)) return ComputeFlags.NO_REWRITE;
                // An unknown destructive packet implementation must be re-reviewed before it is enabled.
                disable(method(node, "handle", "(L" + CONTEXT + ";)V"));
                context.audit("Disabled unreviewed trader dismissal handler");
            } else {
                rewrite(node);
                context.audit("Scope trader dismissal to the exact active server menu and its leashed llamas");
            }
            return ComputeFlags.COMPUTE_FRAMES;
        }
    }

    private static MethodNode method(ClassNode node, String name, String desc) {
        return node.methods.stream().filter(m -> m.name.equals(name) && m.desc.equals(desc)).findFirst()
                .orElseThrow(() -> new IllegalStateException("Review " + node.name + "." + name));
    }

    public static void rewrite(ClassNode node) {
        switch (node.name) {
            case PACKET -> packet(node);
            case EFFECT -> effects(node);
            case UI -> client(node);
            default -> throw new IllegalArgumentException(node.name);
        }
    }

    private static void clear(MethodNode m) {
        m.instructions.clear();
        m.tryCatchBlocks.clear();
        if (m.localVariables != null) m.localVariables.clear();
        m.visibleLocalVariableAnnotations = null;
        m.invisibleLocalVariableAnnotations = null;
    }

    private static void disable(MethodNode m) {
        clear(m);
        m.instructions.add(new InsnNode(RETURN));
    }

    private static void packet(ClassNode node) {
        MethodNode handle = method(node, "handle", "(L" + CONTEXT + ";)V");
        if (node.fields.stream().noneMatch(f -> f.name.equals("merchantId") && f.desc.equals("I"))) {
            disable(handle);
            return;
        }
        clear(handle);
        LabelNode done = new LabelNode();
        InsnList i = handle.instructions;
        i.add(new VarInsnNode(ALOAD, 0));
        i.add(new MethodInsnNode(INVOKEVIRTUAL, CONTEXT, "side", "()L" + SIDE + ";", false));
        i.add(new FieldInsnNode(GETSTATIC, SIDE, "SERVER", "L" + SIDE + ";"));
        i.add(new JumpInsnNode(IF_ACMPNE, done));
        i.add(new VarInsnNode(ALOAD, 0));
        i.add(new MethodInsnNode(INVOKEVIRTUAL, CONTEXT, "sender", "()Lnet/minecraft/world/entity/player/Player;", false));
        i.add(new VarInsnNode(ASTORE, 1));
        i.add(new VarInsnNode(ALOAD, 1));
        i.add(new TypeInsnNode(INSTANCEOF, PLAYER));
        i.add(new JumpInsnNode(IFEQ, done));
        i.add(new VarInsnNode(ALOAD, 1));
        i.add(new TypeInsnNode(CHECKCAST, PLAYER));
        i.add(new VarInsnNode(ALOAD, 0));
        i.add(new MethodInsnNode(INVOKEVIRTUAL, CONTEXT, "message", "()Ljava/lang/Object;", false));
        i.add(new TypeInsnNode(CHECKCAST, PACKET));
        i.add(new FieldInsnNode(GETFIELD, PACKET, "merchantId", "I"));
        i.add(new MethodInsnNode(INVOKESTATIC, GUARD, "request", "(L" + PLAYER + ";I)V", false));
        i.add(done);
        i.add(new InsnNode(RETURN));
    }

    private static MethodInsnNode call(MethodNode method, String owner, String name) {
        MethodInsnNode result = null;
        for (AbstractInsnNode i : method.instructions) if (i instanceof MethodInsnNode c
                && c.owner.equals(owner) && c.name.equals(name)) {
            if (result != null) return null;
            result = c;
        }
        return result;
    }

    private static InvokeDynamicInsnNode task(MethodNode m, String type) {
        InvokeDynamicInsnNode result = null;
        for (AbstractInsnNode i : m.instructions) if (i instanceof InvokeDynamicInsnNode d
                && d.name.equals("run") && d.desc.equals("(L" + type + ";)" + RUN)) {
            if (result != null) return null;
            result = d;
        }
        return result;
    }

    private static void effects(ClassNode node) {
        String living = "net/minecraft/world/entity/LivingEntity";
        String llama = "net/minecraft/world/entity/animal/equine/TraderLlama";
        MethodNode drink = method(node, "drinkInvisibilityPotionAndLeave", "(L" + PLAYER + ";L" + living + ";)V");
        MethodNode lead = method(node, "makeTraderLlamaLeave", "(L" + PLAYER + ";L" + llama + ";)V");
        MethodInsnNode potion = call(drink, "net/minecraft/world/item/alchemy/PotionContents", "createItemStack");
        InvokeDynamicInsnNode endDrink = task(drink, living), endLead = task(lead, llama);
        if (potion == null || !potion.desc.endsWith(")" + STACK) || endDrink == null || endLead == null
                || node.interfaces.contains(GUARD + "$BoundEffects")) return;
        drink.instructions.insert(potion, new MethodInsnNode(INVOKESTATIC, GUARD, "rememberDrink", "(" + STACK + ")" + STACK, false));
        bind(drink, endDrink);
        bind(lead, endLead);
        node.interfaces.add(GUARD + "$BoundEffects");
    }

    private static void bind(MethodNode m, InvokeDynamicInsnNode task) {
        InsnList i = new InsnList();
        i.add(new VarInsnNode(ALOAD, 1));
        i.add(new MethodInsnNode(INVOKESTATIC, GUARD, "bindCompletion", "(" + RUN + ENTITY + ")" + RUN, false));
        m.instructions.insert(task, i);
    }

    private static void client(ClassNode node) {
        MethodNode choose = method(node, "getLeavingMerchant", "(" + SCREEN + ")" + ENTITY);
        MethodNode button = method(node, "addLeaveButton", "(" + SCREEN + ENTITY + ")V");
        MethodInsnNode id = call(button, "net/minecraft/world/entity/Entity", "getId");
        clear(choose);
        if (id == null || !id.desc.equals("()I")) {
            choose.instructions.add(new InsnNode(ACONST_NULL));
        } else {
            choose.instructions.add(new VarInsnNode(ALOAD, 0));
            choose.instructions.add(new MethodInsnNode(INVOKESTATIC, CLIENT, "candidate", "(" + SCREEN + ")" + ENTITY, false));
            button.instructions.insertBefore(id, new VarInsnNode(ALOAD, 0));
            button.instructions.set(id, new MethodInsnNode(INVOKESTATIC, CLIENT, "buttonId", "(" + ENTITY + SCREEN + ")I", false));
        }
        choose.instructions.add(new InsnNode(ARETURN));
    }
}
