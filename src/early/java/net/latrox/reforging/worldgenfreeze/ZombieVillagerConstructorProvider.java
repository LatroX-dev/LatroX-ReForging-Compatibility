package net.latrox.reforging.worldgenfreeze;

import java.util.HexFormat;
import java.util.Set;
import net.neoforged.neoforgespi.transformation.*;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;

/** Constructor-only candidate; keeps original archives, saved-data loading and spawn finalization intact. */
public final class ZombieVillagerConstructorProvider implements ClassProcessorProvider, Opcodes {
    public static final String TARGET = "net/minecraft/world/entity/monster/zombie/ZombieVillager";
    public static final String HASH = "abbf6b0f16672f135d30fdc3ebcced708888ff785dc349069571e02e5e8a8b52";
    public static final String HELPER = "reforging$initializeConstructorVillagerData";
    public static final String DATA = "net/minecraft/world/entity/npc/villager/VillagerData";
    public static final String DESC = "()L" + DATA + ";";
    private static final String LEVEL = "net/minecraft/world/level/Level";
    private static final String SERVER_LEVEL = "net/minecraft/server/level/ServerLevel";
    private static final String SERVER = "net/minecraft/server/MinecraftServer";

    @Override public void createProcessors(Context context, Collector collector) { collector.add(new Processor()); }

    public static final class Processor implements ClassProcessor {
        @Override public ProcessorName name() { return new ProcessorName("reforging", "zombie_villager_constructor_biome"); }
        @Override public Set<ProcessorName> runsBefore() { return Set.of(ClassProcessorIds.MIXIN); }
        @Override public boolean handlesClass(SelectionContext context) {
            return !context.empty() && TARGET.equals(context.type().getInternalName());
        }
        @Override public ComputeFlags processClass(TransformationContext context) {
            verify(context.initialSha256());
            rewrite(context.node());
            context.audit("Avoid the provisional zero-position biome lookup only during off-thread ServerLevel zombie-villager construction");
            return ComputeFlags.COMPUTE_FRAMES;
        }
    }

    public static void verify(byte[] originalHash) {
        if (!HASH.equals(HexFormat.of().formatHex(originalHash))) {
            throw new IllegalStateException("Review the ReForging zombie-villager constructor repair after an upstream class change");
        }
    }

    public static void rewrite(ClassNode node) {
        require(TARGET.equals(node.name), "Unrelated target");
        require(node.methods.stream().noneMatch(m -> m.name.equals(HELPER)), "Constructor helper already exists");
        MethodNode define = method(node, "defineSynchedData", "(Lnet/minecraft/network/syncher/SynchedEntityData$Builder;)V");
        MethodNode initializer = method(node, "initializeVillagerData", DESC);
        require((initializer.access & ACC_PRIVATE) != 0 && (initializer.access & ACC_STATIC) == 0,
                "Expected the native private instance initializer");

        MethodInsnNode constructorCall = null;
        int calls = 0;
        for (var instruction : define.instructions) {
            if (instruction instanceof MethodInsnNode call && isCall(call, INVOKEVIRTUAL, TARGET, "initializeVillagerData", DESC)) {
                require(previousCode(call) instanceof VarInsnNode load && load.getOpcode() == ALOAD && load.var == 0,
                        "Constructor call no longer targets this entity");
                constructorCall = call; calls++;
            }
        }
        require(calls == 1, "Expected exactly one initializer call in defineSynchedData");

        // Clone the actual loaded method, retaining the exact registry/random draw,
        // profession choice, default level and return logic. Never alter its original.
        MethodNode helper = new MethodNode(ASM9, ACC_PRIVATE | ACC_SYNTHETIC, HELPER, DESC, null, null);
        initializer.accept(helper);
        MethodInsnNode defaults = null;
        int defaultCalls = 0;
        for (var instruction : helper.instructions) {
            if (instruction instanceof MethodInsnNode call && isCall(call, INVOKESTATIC,
                    "net/minecraft/world/entity/npc/villager/Villager", "createDefaultVillagerData", DESC)) {
                defaults = call; defaultCalls++;
            }
        }
        require(defaultCalls == 1, "Expected exactly one provisional default-data creation");
        AbstractInsnNode[] biome = new AbstractInsnNode[8];
        var cursor = nextCode(defaults);
        for (int i = 0; i < biome.length; i++) {
            require(cursor != null, "Incomplete provisional biome expression");
            biome[i] = cursor; cursor = nextCode(cursor);
        }
        require(isLoad(biome[0], 1)
                && isCall(biome[1], INVOKEVIRTUAL, LEVEL, "registryAccess", "()Lnet/minecraft/core/RegistryAccess;")
                && isLoad(biome[2], 1) && isLoad(biome[3], 0)
                && isCall(biome[4], INVOKEVIRTUAL, TARGET, "blockPosition", "()Lnet/minecraft/core/BlockPos;")
                && isCall(biome[5], INVOKEVIRTUAL, LEVEL, "getBiome", "(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/core/Holder;")
                && isCall(biome[6], INVOKESTATIC, "net/minecraft/world/entity/npc/villager/VillagerType", "byBiome", "(Lnet/minecraft/core/Holder;)Lnet/minecraft/resources/ResourceKey;")
                && isCall(biome[7], INVOKEVIRTUAL, DATA, "withType", "(Lnet/minecraft/core/HolderGetter$Provider;Lnet/minecraft/resources/ResourceKey;)L" + DATA + ";")
                && cursor instanceof VarInsnNode store && store.getOpcode() == ASTORE && store.var == 3,
                "Native provisional biome expression changed");
        for (var instruction : biome) helper.instructions.remove(instruction);

        // Client levels and the owning server thread still execute the untouched native
        // method. Only worker-thread construction uses the biome-free provisional copy.
        var nativePath = new LabelNode();
        var gate = new InsnList();
        gate.add(new VarInsnNode(ALOAD, 0));
        gate.add(new MethodInsnNode(INVOKEVIRTUAL, TARGET, "level", "()L" + LEVEL + ";", false));
        gate.add(new TypeInsnNode(INSTANCEOF, SERVER_LEVEL));
        gate.add(new JumpInsnNode(IFEQ, nativePath));
        gate.add(new VarInsnNode(ALOAD, 0));
        gate.add(new MethodInsnNode(INVOKEVIRTUAL, TARGET, "level", "()L" + LEVEL + ";", false));
        gate.add(new TypeInsnNode(CHECKCAST, SERVER_LEVEL));
        gate.add(new MethodInsnNode(INVOKEVIRTUAL, SERVER_LEVEL, "getServer", "()L" + SERVER + ";", false));
        gate.add(new MethodInsnNode(INVOKEVIRTUAL, SERVER, "isSameThread", "()Z", false));
        gate.add(new JumpInsnNode(IFNE, nativePath));
        helper.instructions.insert(gate);
        helper.instructions.add(nativePath);
        helper.instructions.add(new VarInsnNode(ALOAD, 0));
        helper.instructions.add(new MethodInsnNode(INVOKEVIRTUAL, TARGET, "initializeVillagerData", DESC, false));
        helper.instructions.add(new InsnNode(ARETURN));
        // A new branch and removed expression require fresh frames from the loader.
        for (var instruction : helper.instructions.toArray()) {
            if (instruction instanceof FrameNode) helper.instructions.remove(instruction);
        }

        // Commit only after every original shape check succeeded. Saved-data fallback
        // method handles still target initializeVillagerData, never this new helper.
        node.methods.add(helper);
        constructorCall.name = HELPER;
    }

    private static MethodNode method(ClassNode node, String name, String descriptor) {
        var matches = node.methods.stream().filter(m -> m.name.equals(name) && m.desc.equals(descriptor)).toList();
        require(matches.size() == 1, "Expected one method: " + name + descriptor);
        return matches.getFirst();
    }
    private static AbstractInsnNode nextCode(AbstractInsnNode instruction) {
        do { instruction = instruction.getNext(); } while (instruction != null && instruction.getOpcode() < 0);
        return instruction;
    }
    private static AbstractInsnNode previousCode(AbstractInsnNode instruction) {
        do { instruction = instruction.getPrevious(); } while (instruction != null && instruction.getOpcode() < 0);
        return instruction;
    }
    private static boolean isLoad(AbstractInsnNode instruction, int local) {
        return instruction instanceof VarInsnNode load && load.getOpcode() == ALOAD && load.var == local;
    }
    private static boolean isCall(AbstractInsnNode instruction, int opcode, String owner, String name, String descriptor) {
        return instruction instanceof MethodInsnNode call && call.getOpcode() == opcode && call.owner.equals(owner)
                && call.name.equals(name) && call.desc.equals(descriptor) && !call.itf;
    }
    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }
}
