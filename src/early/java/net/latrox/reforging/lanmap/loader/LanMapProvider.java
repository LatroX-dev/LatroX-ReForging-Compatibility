package net.latrox.reforging.lanmap.loader;

import java.util.HexFormat;
import java.util.Map;
import java.util.Set;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforgespi.transformation.*;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;

/** Intercepts the multiplayer-address branch before Xaero opens or migrates a root. */
public final class LanMapProvider implements ClassProcessorProvider, Opcodes {
    private static final String MAP = "xaero/map/MapProcessor";
    private static final String MINIMAP = "xaero/hud/minimap/world/state/MinimapWorldStateUpdater";
    private static final String WORLD = "xaero/map/world/MapWorld";
    private static final String DIMENSION = "xaero/map/world/MapDimension";
    private static final String FILES = "xaero/map/file/MapSaveLoad";
    private static final String LISTENER = "Lnet/minecraft/client/multiplayer/ClientPacketListener;";
    private static final String CLIENT = "net/latrox/reforging/lanmap/LanMapClientRoots";
    private static final String MARKER = CLIENT + "$ManagedRootSupport";
    private static final String STRING = "Ljava/lang/String;";
    private static final String PATH = "Ljava/nio/file/Path;";
    private static final Map<String, String> HASHES = Map.of(
            MAP, "f1fd9349ae8e49a815370a04bc2ae76b115d69c371c986da4d0a3c1211f9c313",
            MINIMAP, "9fd594ae350c6783e79fe1c9527f30c08623aa91003f973af40c1a0a483f223e",
            WORLD, "34fd79d91621d30afe8203f3f393bd201d12ddfcf0592b0b1822be1525738591",
            DIMENSION, "35aa4822cd8067de589e737dcc582dcc91d20e874376c5326ac183088cfb9069",
            FILES, "045da40622ca063419618d14a8de910e4cae6c06b39a60d5d026b7ca08b425ec");

    @Override
    public void createProcessors(Context context, Collector collector) {
        collector.add(new Processor());
    }

    public static final class Processor implements ClassProcessor {
        @Override public ProcessorName name() { return new ProcessorName("reforging", "lan_map_roots"); }
        @Override public Set<ProcessorName> runsBefore() { return Set.of(ClassProcessorIds.MIXIN); }
        @Override public boolean handlesClass(SelectionContext context) {
            return !context.empty() && HASHES.containsKey(context.type().getInternalName())
                    && FMLEnvironment.getDist().isClient();
        }

        @Override public ComputeFlags processClass(TransformationContext context) {
            ClassNode node = context.node();
            if (!HASHES.get(node.name).equals(HexFormat.of().formatHex(context.initialSha256()))) {
                context.audit("Unreviewed Xaero class, keeping native map root selection");
                return ComputeFlags.NO_REWRITE;
            }
            try {
                rewrite(node);
            } catch (IllegalStateException incompatible) {
                context.audit("Keeping native Xaero root selection: " + incompatible.getMessage());
                return ComputeFlags.NO_REWRITE;
            }
            context.audit("Resolve the integrated LAN guest's automatic root before Xaero opens its files");
            return ComputeFlags.COMPUTE_MAXS;
        }
    }

    public static void rewrite(ClassNode node) {
        if (node.interfaces.contains(MARKER)) throw new IllegalStateException("Duplicate Xaero LAN transformer");
        switch (node.name) {
            case MAP, MINIMAP -> patchAddress(node);
            case WORLD, DIMENSION -> patchLegacyFolder(node);
            case FILES -> checkNullLegacyId(node);
            default -> throw new IllegalArgumentException(node.name);
        }
        // Each patch validates every affected site before editing. Enable only once every class has opted in.
        node.interfaces.add(MARKER);
    }

    private static void patchAddress(ClassNode node) {
        boolean worldMap = MAP.equals(node.name);
        if (!worldMap && !MINIMAP.equals(node.name)) throw new IllegalArgumentException(node.name);
        String methodName = worldMap ? "getMainId" : "getAutoRootContainerPath";
        String descriptor = worldMap ? "(I" + LISTENER + ")" + STRING : "(I)Lxaero/hud/path/XaeroPath;";
        MethodNode method = node.methods.stream().filter(m -> m.name.equals(methodName) && m.desc.equals(descriptor))
                .findFirst().orElseThrow(() -> new IllegalStateException("Missing Xaero address-root method in " + node.name));

        InvokeDynamicInsnNode rootName = null;
        int addressFlag = -1;
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof MethodInsnNode call && call.owner.equals(CLIENT))
                throw new IllegalStateException("Duplicate Xaero LAN root transformer");
            if (insn instanceof FieldInsnNode field && field.getOpcode() == GETFIELD
                    && field.owner.equals("net/minecraft/client/multiplayer/ServerData")
                    && field.name.equals("ip") && field.desc.equals(STRING)) {
                AbstractInsnNode loadData = previous(field);
                AbstractInsnNode branch = previous(loadData);
                AbstractInsnNode flag = previous(branch);
                if (addressFlag != -1 || !(loadData instanceof VarInsnNode load) || load.getOpcode() != ALOAD
                        || !(branch instanceof JumpInsnNode jump) || jump.getOpcode() != IFEQ
                        || !(flag instanceof VarInsnNode value) || value.getOpcode() != ILOAD)
                    throw new IllegalStateException("Changed Xaero address option");
                addressFlag = value.var;
            }
            if (insn instanceof InvokeDynamicInsnNode concat && concat.desc.equals("(" + STRING + ")" + STRING)
                    && concat.bsm.getOwner().equals("java/lang/invoke/StringConcatFactory")
                    && concat.bsm.getName().equals("makeConcatWithConstants") && concat.bsmArgs.length == 1
                    && ("Multiplayer_" + (char) 1).equals(concat.bsmArgs[0])) {
                if (rootName != null) throw new IllegalStateException("Ambiguous Xaero address-root construction");
                rootName = concat;
            }
        }
        if (rootName == null || addressFlag != (worldMap ? 8 : 7))
            throw new IllegalStateException("Changed Xaero address-root construction in " + node.name);

        // The validated native name is already on the stack. Keep all other native branches untouched.
        InsnList hook = new InsnList();
        if (worldMap) {
            hook.add(new VarInsnNode(ALOAD, 2));
        } else {
            hook.add(new VarInsnNode(ALOAD, 0));
            hook.add(new FieldInsnNode(GETFIELD, MINIMAP, "connection", LISTENER));
        }
        hook.add(new VarInsnNode(ILOAD, 1)); // Xaero's filename format version, including its legacy lookups.
        hook.add(new VarInsnNode(ILOAD, addressFlag));
        hook.add(new MethodInsnNode(INVOKESTATIC, CLIENT, worldMap ? "mapRoot" : "waypointRoot",
                "(" + STRING + LISTENER + "IZ)" + STRING, false));
        method.instructions.insert(rootName, hook);
    }

    private static void checkNullLegacyId(ClassNode node) {
        MethodNode method = method(node, "getOldFolder", "(" + STRING + STRING + ")" + PATH);
        // The native method deliberately returns null for a null old ID, before constructing any path.
        AbstractInsnNode first = method.instructions.getFirst();
        while (first != null && first.getOpcode() < 0) first = first.getNext();
        if (!(first instanceof VarInsnNode load) || load.getOpcode() != ALOAD || load.var != 1
                || !(next(first) instanceof JumpInsnNode jump) || jump.getOpcode() != IFNONNULL
                || next(jump) == null || next(jump).getOpcode() != ACONST_NULL
                || next(next(jump)) == null || next(next(jump)).getOpcode() != ARETURN)
            throw new IllegalStateException("Xaero no-legacy-folder contract changed");
    }

    private static void patchLegacyFolder(ClassNode node) {
        boolean serverConfig = node.name.equals(WORLD);
        MethodNode method = serverConfig ? method(node, "loadConfig", "(" + PATH + "I)V")
                : method(node, "loadConfigUnsynced", "(I)V");
        String owner = serverConfig ? FILES : DIMENSION;
        String sourceMethod = serverConfig ? "getOldFolder" : "getOldFolderPath";
        String descriptor = serverConfig ? "(" + STRING + STRING + ")" + PATH : "()" + PATH;
        MethodInsnNode source = null;
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof MethodInsnNode call && call.getOpcode() == INVOKEVIRTUAL && call.owner.equals(owner)
                    && call.name.equals(sourceMethod) && call.desc.equals(descriptor)) {
                if (source != null) throw new IllegalStateException("Ambiguous Xaero legacy source lookup");
                source = call;
            }
        }
        if (source == null || !(next(source) instanceof VarInsnNode store) || store.getOpcode() != ASTORE
                || store.var != (serverConfig ? 10 : 4))
            throw new IllegalStateException("Changed Xaero legacy source lookup");
        if (!serverConfig) {
            AbstractInsnNode head = previous(previous(source));
            if (!(head instanceof VarInsnNode current) || current.getOpcode() != ASTORE || current.var != 3
                    || previous(current) == null || previous(current).getOpcode() != ACONST_NULL
                    || !(previous(previous(current)) instanceof VarInsnNode folder) || folder.getOpcode() != ASTORE
                    || folder.var != 2 || !(previous(folder) instanceof MethodInsnNode get)
                    || !get.owner.equals(DIMENSION) || !get.name.equals("getMainFolderPath") || !get.desc.equals("()" + PATH))
                throw new IllegalStateException("Changed Xaero current dimension folder");
        }
        // Native move is conditional on destination absent AND source present. For a managed connection's
        // null old ID, source=destination makes the condition false without probing an unrelated sibling.
        InsnList hook = new InsnList();
        hook.add(new VarInsnNode(ALOAD, serverConfig ? 1 : 2));
        hook.add(new MethodInsnNode(INVOKESTATIC, "java/util/Objects", "requireNonNullElse",
                "(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;", false));
        hook.add(new TypeInsnNode(CHECKCAST, "java/nio/file/Path"));
        method.instructions.insert(source, hook);
    }

    private static MethodNode method(ClassNode node, String name, String descriptor) {
        return node.methods.stream().filter(m -> m.name.equals(name) && m.desc.equals(descriptor))
                .findFirst().orElseThrow(() -> new IllegalStateException("Missing " + node.name + "." + name));
    }

    private static AbstractInsnNode next(AbstractInsnNode insn) {
        if (insn == null) return null;
        AbstractInsnNode after = insn.getNext();
        while (after != null && after.getOpcode() < 0) after = after.getNext();
        return after;
    }

    private static AbstractInsnNode previous(AbstractInsnNode insn) {
        if (insn == null) return null;
        AbstractInsnNode before = insn.getPrevious();
        while (before != null && before.getOpcode() < 0) before = before.getPrevious();
        return before;
    }
}
