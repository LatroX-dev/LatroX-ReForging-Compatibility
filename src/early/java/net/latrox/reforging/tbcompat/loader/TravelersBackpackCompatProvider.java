package net.latrox.reforging.tbcompat.loader;

import java.util.HexFormat;
import java.util.Map;
import java.util.Set;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforgespi.transformation.ClassProcessor;
import net.neoforged.neoforgespi.transformation.ClassProcessorIds;
import net.neoforged.neoforgespi.transformation.ClassProcessorProvider;
import net.neoforged.neoforgespi.transformation.ProcessorName;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.VarInsnNode;

/**
 * Exact-SHA-256 guarded compatibility hooks for Traveler's Backpack 11.2.10 sleeping bag
 * reliability and visibility. Original third-party archive remains untouched.
 */
public final class TravelersBackpackCompatProvider implements ClassProcessorProvider, Opcodes {
    public static final String SERVER_ACTIONS = "com/tiviacz/travelersbackpack/common/ServerActions";
    public static final String EVENT_HANDLER = "com/tiviacz/travelersbackpack/handlers/NeoForgeEventHandler";
    public static final String BACKPACK_SCREEN = "com/tiviacz/travelersbackpack/client/screens/BackpackScreen";
    public static final String SLEEPING_BAG_BUTTON = "com/tiviacz/travelersbackpack/client/screens/buttons/SleepingBagButton";

    private static final String HELPER = "net/latrox/reforging/tbcompat/TravelersBackpackCompat";
    private static final String CLIENT_HELPER = "net/latrox/reforging/tbcompat/TravelersBackpackClientCompat";
    private static final String EQUIP_BUTTON = "com/tiviacz/travelersbackpack/client/screens/buttons/EquipButton";
    private static final String WRAPPER = "com/tiviacz/travelersbackpack/inventory/BackpackWrapper";
    private static final String PLAYER = "Lnet/minecraft/world/entity/player/Player;";
    private static final String BLOCK_POS = "Lnet/minecraft/core/BlockPos;";
    private static final String WAKE_UP_EVENT = "Lnet/neoforged/neoforge/event/entity/player/PlayerWakeUpEvent;";

    public static final Map<String, String> HASHES = Map.of(
            SERVER_ACTIONS, "511fd5066cf031f681e65fce14fe28c7736d084c7c961165fd131abb1904ca55",
            EVENT_HANDLER, "457291bc80199b0c5594bf462ed0658fe1a61b6f0ec602a06d09354712dbdbff",
            BACKPACK_SCREEN, "0ba733969e6efdfecf5afe2c6ddd9243b6e8bee2412759e4abe00c9795327d7d",
            SLEEPING_BAG_BUTTON, "77152418593c0e8a1fadadcd6f8006fd88f39281f63796c12da3a33ce415b61a");

    @Override
    public void createProcessors(Context context, Collector collector) {
        collector.add(new Processor());
    }

    public static final class Processor implements ClassProcessor {
        @Override public ProcessorName name() { return new ProcessorName("reforging", "travelers_backpack_compat"); }
        @Override public Set<ProcessorName> runsBefore() { return Set.of(ClassProcessorIds.MIXIN); }

        @Override
        public boolean handlesClass(SelectionContext context) {
            if (context.empty()) return false;
            String name = context.type().getInternalName();
            if (!HASHES.containsKey(name)) return false;
            if ((BACKPACK_SCREEN.equals(name) || SLEEPING_BAG_BUTTON.equals(name))
                    && !FMLEnvironment.getDist().isClient()) {
                return false;
            }
            return true;
        }

        @Override
        public ComputeFlags processClass(TransformationContext context) {
            ClassNode node = context.node();
            String expected = HASHES.get(node.name);
            if (expected == null || !expected.equals(HexFormat.of().formatHex(context.initialSha256()))) {
                context.audit("Unreviewed Traveler's Backpack class, keeping native behavior: " + node.name);
                return ComputeFlags.NO_REWRITE;
            }
            try {
                boolean needsFrames = rewrite(node);
                context.audit("Applied guarded Traveler's Backpack sleeping bag compatibility to " + node.name);
                return needsFrames ? ComputeFlags.COMPUTE_FRAMES : ComputeFlags.COMPUTE_MAXS;
            } catch (IllegalStateException incompatible) {
                context.audit("Keeping native Traveler's Backpack behavior for " + node.name + ": " + incompatible.getMessage());
                return ComputeFlags.NO_REWRITE;
            }
        }
    }

    /** Returns true if new branch frames were introduced and COMPUTE_FRAMES is required. */
    public static boolean rewrite(ClassNode node) {
        for (MethodNode method : node.methods) {
            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof MethodInsnNode call
                        && (HELPER.equals(call.owner) || CLIENT_HELPER.equals(call.owner))) {
                    throw new IllegalStateException("Duplicate Traveler's Backpack transformation");
                }
            }
        }
        return switch (node.name) {
            case SERVER_ACTIONS -> { patchServerActions(node); yield true; }
            case EVENT_HANDLER -> { patchEventHandler(node); yield true; }
            case BACKPACK_SCREEN -> { patchBackpackScreen(node); yield false; }
            case SLEEPING_BAG_BUTTON -> { patchSleepingBagButton(node); yield false; }
            default -> throw new IllegalArgumentException("Unexpected target: " + node.name);
        };
    }

    private static void patchServerActions(ClassNode node) {
        MethodNode method = requireMethod(node, "toggleSleepingBag", "(" + PLAYER + BLOCK_POS + "ZZ)V");
        if ((method.access & ACC_STATIC) == 0) {
            throw new IllegalStateException("toggleSleepingBag is no longer static");
        }
        LabelNode original = new LabelNode();
        InsnList hook = new InsnList();
        hook.add(new VarInsnNode(ILOAD, 2)); // isEquipped
        hook.add(new JumpInsnNode(IFEQ, original));
        hook.add(new VarInsnNode(ILOAD, 3)); // isShiftPressed (detach keeps native flow)
        hook.add(new JumpInsnNode(IFNE, original));
        hook.add(new VarInsnNode(ALOAD, 0)); // player
        hook.add(new VarInsnNode(ALOAD, 1)); // pos
        hook.add(new MethodInsnNode(INVOKESTATIC, HELPER, "quickUseSleepingBag",
                "(" + PLAYER + BLOCK_POS + ")V", false));
        hook.add(new InsnNode(RETURN));
        hook.add(original);
        method.instructions.insert(hook);
    }

    private static void patchEventHandler(ClassNode node) {
        MethodNode method = requireMethod(node, "playerWakeUp", "(" + WAKE_UP_EVENT + ")V");
        if ((method.access & ACC_STATIC) == 0) {
            throw new IllegalStateException("playerWakeUp is no longer static");
        }
        LabelNode original = new LabelNode();
        InsnList hook = new InsnList();
        hook.add(new VarInsnNode(ALOAD, 0));
        hook.add(new MethodInsnNode(INVOKESTATIC, HELPER, "onPlayerWakeUp",
                "(" + WAKE_UP_EVENT + ")Z", false));
        hook.add(new JumpInsnNode(IFEQ, original));
        hook.add(new InsnNode(RETURN));
        hook.add(original);
        method.instructions.insert(hook);
    }

    private static void patchBackpackScreen(ClassNode node) {
        int patched = 0;
        for (MethodNode method : node.methods) {
            if (!method.name.equals("lambda$renderScreen$4")
                    && !method.name.equals("lambda$extractTooltip$0")
                    && !method.name.equals("lambda$mouseClicked$0")) {
                continue;
            }
            TypeInsnNode target = null;
            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof TypeInsnNode type && type.getOpcode() == INSTANCEOF
                        && EQUIP_BUTTON.equals(type.desc)) {
                    if (target != null) {
                        throw new IllegalStateException("Ambiguous EquipButton check in " + method.name);
                    }
                    target = type;
                }
            }
            if (target == null) {
                throw new IllegalStateException("Missing EquipButton check in " + method.name);
            }
            method.instructions.set(target, new MethodInsnNode(INVOKESTATIC, CLIENT_HELPER,
                    "isAlwaysVisibleButton", "(Ljava/lang/Object;)Z", false));
            patched++;
        }
        if (patched != 3) {
            throw new IllegalStateException("Expected 3 BackpackScreen button-visibility lambdas, found " + patched);
        }
    }

    private static void patchSleepingBagButton(ClassNode node) {
        MethodNode method = requireMethod(node, "mouseClicked",
                "(Lnet/minecraft/client/input/MouseButtonEvent;Z)Z");
        int patched = 0;
        for (AbstractInsnNode insn = method.instructions.getFirst(); insn != null; insn = insn.getNext()) {
            if (insn instanceof MethodInsnNode call && call.getOpcode() == INVOKEVIRTUAL
                    && WRAPPER.equals(call.owner) && "getBackpackOwner".equals(call.name)
                    && ("()" + PLAYER).equals(call.desc)) {
                MethodInsnNode replacement = new MethodInsnNode(INVOKESTATIC, CLIENT_HELPER,
                        "resolveClientOwner", "(L" + WRAPPER + ";)" + PLAYER, false);
                method.instructions.set(call, replacement);
                insn = replacement;
                patched++;
            }
        }
        if (patched != 2) {
            throw new IllegalStateException("Expected 2 getBackpackOwner calls in SleepingBagButton.mouseClicked, found " + patched);
        }
    }

    private static MethodNode requireMethod(ClassNode node, String name, String desc) {
        return node.methods.stream()
                .filter(m -> name.equals(m.name) && desc.equals(m.desc))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("Missing " + node.name + "." + name + desc));
    }
}
