package net.latrox.reforging.rendererstartup;

import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.neoforged.neoforgespi.transformation.*;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.*;

/** Defers only reviewed renderer registrations out of parallel client setup. */
public final class RendererStartupProvider implements ClassProcessorProvider, Opcodes {
    public static final String MOB_EVENTS = "tfar/mobcatcher/ClientEvents";
    public static final String MOB_RENDERER = "tfar/mobcatcher/MobCatcherClient";
    public static final String CORPSE = "de/maxhenkel/corpse/CorpseClientMod";
    public static final String ORITECH = "com/lumengrid/oritechthings/main/OritechThings$ClientModEvent";
    public static final String FURNITURE = "com/mcwfurnitures/kikoz/MacawsFurnitures";
    public static final String HELPER = "reforging$enqueueEntityRenderer";
    public static final Map<String, String> HASHES = Map.of(
            MOB_EVENTS, "a8ec4b3db9dba204b47a3aa4033c63256a546ab3abaaf02cfcc1651b5c3bbe02",
            MOB_RENDERER, "91581bb48477abd0c8d9c60000416fc75ef9ca3ba6b156da6e31c419353e3b83",
            CORPSE, "816bd8b4d0e6ce9a69ad58afa97b51a5244bc1c9f6d4e5329b11a86466b2cee3",
            ORITECH, "b494a737d1a258a90403b21b8e70b7af7994c2f534cd80b39700344e5f8806cd",
            FURNITURE, "7d40ff75e49a73d686bfbe610ea4c0a256739a548e94bcfaf4c012b4b30f4e4b");
    private static final String EVENT = "net/neoforged/fml/event/lifecycle/FMLClientSetupEvent";
    private static final String SETUP_DESC = "(L" + EVENT + ";)V";
    private static final String ENTITY = "net/minecraft/world/entity/EntityType";
    private static final String PROVIDER = "net/minecraft/client/renderer/entity/EntityRendererProvider";
    private static final String RENDERERS = "net/minecraft/client/renderer/entity/EntityRenderers";
    private static final String HOLDER = "net/neoforged/neoforge/registries/DeferredHolder";
    private static final String REGISTER_DESC = "(L" + ENTITY + ";L" + PROVIDER + ";)V";
    private static final String HELPER_DESC = "(L" + ENTITY + ";L" + PROVIDER + ";L" + EVENT + ";)V";
    private static final String ENQUEUE_DESC = "(Ljava/lang/Runnable;)Ljava/util/concurrent/CompletableFuture;";
    private static final Handle METAFACTORY = new Handle(H_INVOKESTATIC,
            "java/lang/invoke/LambdaMetafactory", "metafactory",
            "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/invoke/MethodType;"
                    + "Ljava/lang/invoke/MethodType;Ljava/lang/invoke/MethodHandle;Ljava/lang/invoke/MethodType;)"
                    + "Ljava/lang/invoke/CallSite;", false);

    @Override public void createProcessors(Context context, Collector collector) {
        collector.add(new Processor());
    }

    public static final class Processor implements ClassProcessor {
        @Override public ProcessorName name() {
            return new ProcessorName("reforging", "renderer_startup_queue");
        }
        @Override public Set<ProcessorName> runsBefore() { return Set.of(ClassProcessorIds.MIXIN); }
        @Override public boolean handlesClass(SelectionContext context) {
            return !context.empty() && HASHES.containsKey(context.type().getInternalName())
                    && net.neoforged.fml.loading.FMLEnvironment.getDist().isClient();
        }
        @Override public ComputeFlags processClass(TransformationContext context) {
            verify(context.node().name, context.initialSha256());
            boolean changed = rewrite(context.node());
            context.audit(changed ? "Deferred reviewed entity-renderer registration through client setup enqueueWork"
                    : "Verified the unchanged Mob Catcher renderer helper used by the deferred setup callback");
            if (changed) org.slf4j.LoggerFactory.getLogger("ReForgingRendererStartup").info(
                    "[REFORGING] Deferred guarded client renderer registration: {}", context.node().name);
            return changed ? ComputeFlags.COMPUTE_FRAMES : ComputeFlags.NO_REWRITE;
        }
    }

    public static void verify(String name, byte[] originalHash) {
        require(HASHES.containsKey(name) && HASHES.get(name).equals(HexFormat.of().formatHex(originalHash)),
                "Review ReForging renderer startup compatibility after an upstream class change: " + name);
    }

    /** Public for a separate, explicitly authorized offline transformation check. */
    public static boolean rewrite(ClassNode node) {
        require(HASHES.containsKey(node.name) && "java/lang/Object".equals(node.superName), "Unexpected renderer setup target");
        require(node.methods.stream().noneMatch(m -> m.name.equals(HELPER)), "Renderer queue helper already exists");
        if (node.name.equals(MOB_RENDERER)) {
            MethodNode renderer = method(node, "renderer", "()V", ACC_PUBLIC | ACC_STATIC);
            List<AbstractInsnNode> code = code(renderer);
            require(code.size() == 4 && field(code.get(0), "tfar/mobcatcher/ModItems", "net", "L" + ENTITY + ";")
                    && factory(code.get(1)) && call(code.get(2), INVOKESTATIC, RENDERERS, "register", REGISTER_DESC)
                    && code.get(3).getOpcode() == RETURN, "Mob Catcher renderer helper changed");
            return false;
        }
        if (node.name.equals(MOB_EVENTS)) {
            MethodNode setup = method(node, "registerModels", SETUP_DESC, ACC_PUBLIC | ACC_STATIC);
            List<AbstractInsnNode> code = code(setup);
            require(code.size() == 2 && call(code.get(0), INVOKESTATIC, MOB_RENDERER, "renderer", "()V")
                    && code.get(1).getOpcode() == RETURN, "Mob Catcher setup callback changed");
            InsnList deferred = new InsnList();
            deferred.add(new VarInsnNode(ALOAD, 0));
            deferred.add(runnable("()Ljava/lang/Runnable;", MOB_RENDERER, "renderer", "()V"));
            enqueue(deferred);
            setup.instructions.insertBefore(code.get(0), deferred);
            setup.instructions.remove(code.get(0));
            setup.maxStack = Math.max(setup.maxStack, 2);
            return true;
        }

        // Inspect every affected method before changing any node. Event-bus setup,
        // annotations, native provider factories and their arguments remain in place.
        List<Replacement> replacements = new ArrayList<>();
        if (node.name.equals(CORPSE)) {
            collect(node, "clientSetup", ACC_STATIC, 0, "de/maxhenkel/corpse/CorpseMod",
                    List.of("CORPSE_ENTITY_TYPE"), replacements);
        } else if (node.name.equals(ORITECH)) {
            collect(node, "onClientSetup", ACC_PUBLIC | ACC_STATIC, 0,
                    "com/lumengrid/oritechthings/entity/ModEntities", List.of("AMETHYST_FISH"), replacements);
        } else {
            require(node.name.equals(FURNITURE), "Unexpected direct-registration target");
            collect(node, "onFMLCLientSetup", ACC_PUBLIC, 1, "com/mcwfurnitures/kikoz/init/EntityInit",
                    List.of("CHAIR", "COUCH"), replacements);
            collect(node, "onClientSetup", ACC_PRIVATE, 1, "com/mcwfurnitures/kikoz/init/EntityInit",
                    List.of("CHAIR"), replacements);
        }
        long allCalls = node.methods.stream().flatMap(m -> code(m).stream())
                .filter(i -> call(i, INVOKESTATIC, RENDERERS, "register", REGISTER_DESC)).count();
        require(allCalls == replacements.size(), "Unexpected additional direct renderer registrations");
        MethodNode helper = queueHelper();
        for (Replacement change : replacements) {
            change.method.instructions.insertBefore(change.call, new VarInsnNode(ALOAD, change.eventLocal));
            change.method.instructions.set(change.call,
                    new MethodInsnNode(INVOKESTATIC, node.name, HELPER, HELPER_DESC, false));
            change.method.maxStack = Math.max(change.method.maxStack, 3);
        }
        node.methods.add(helper);
        return true;
    }

    private record Replacement(MethodNode method, MethodInsnNode call, int eventLocal) {}

    private static void collect(ClassNode node, String name, int access, int eventLocal,
                                String entityOwner, List<String> expectedFields, List<Replacement> result) {
        MethodNode method = method(node, name, SETUP_DESC, access);
        List<AbstractInsnNode> instructions = code(method);
        int found = 0;
        for (int index = 0; index < instructions.size(); index++) {
            AbstractInsnNode instruction = instructions.get(index);
            require(!(instruction instanceof JumpInsnNode || instruction instanceof TableSwitchInsnNode
                    || instruction instanceof LookupSwitchInsnNode), "Unexpected setup control flow: " + name);
            require(!(instruction instanceof MethodInsnNode invocation && invocation.name.equals("enqueueWork")),
                    "Setup callback is already deferred: " + name);
            if (!call(instruction, INVOKESTATIC, RENDERERS, "register", REGISTER_DESC)) continue;
            require(found < expectedFields.size() && index >= 4, "Unexpected renderer registration count: " + name);
            require(field(instructions.get(index - 4), entityOwner, expectedFields.get(found), "L" + HOLDER + ";")
                    && call(instructions.get(index - 3), INVOKEVIRTUAL, HOLDER, "get", "()Ljava/lang/Object;")
                    && instructions.get(index - 2) instanceof TypeInsnNode cast && cast.getOpcode() == CHECKCAST
                    && cast.desc.equals(ENTITY) && factory(instructions.get(index - 1)),
                    "Native renderer/provider argument sequence changed: " + name);
            result.add(new Replacement(method, (MethodInsnNode) instruction, eventLocal));
            found++;
        }
        require(found == expectedFields.size() && instructions.getLast().getOpcode() == RETURN,
                "Incomplete setup registrations: " + name);
    }

    private static MethodNode queueHelper() {
        MethodNode helper = new MethodNode(ASM9, ACC_PRIVATE | ACC_STATIC | ACC_SYNTHETIC,
                HELPER, HELPER_DESC, null, null);
        helper.instructions.add(new VarInsnNode(ALOAD, 2));
        helper.instructions.add(new VarInsnNode(ALOAD, 0));
        helper.instructions.add(new VarInsnNode(ALOAD, 1));
        helper.instructions.add(runnable("(L" + ENTITY + ";L" + PROVIDER + ";)Ljava/lang/Runnable;",
                RENDERERS, "register", REGISTER_DESC));
        enqueue(helper.instructions);
        helper.instructions.add(new InsnNode(RETURN));
        helper.maxLocals = 3;
        helper.maxStack = 3;
        return helper;
    }

    private static InvokeDynamicInsnNode runnable(String descriptor, String owner, String name, String implementation) {
        return new InvokeDynamicInsnNode("run", descriptor, METAFACTORY, Type.getMethodType("()V"),
                new Handle(H_INVOKESTATIC, owner, name, implementation, false), Type.getMethodType("()V"));
    }

    private static void enqueue(InsnList instructions) {
        instructions.add(new MethodInsnNode(INVOKEVIRTUAL, EVENT, "enqueueWork", ENQUEUE_DESC, false));
        instructions.add(new InsnNode(POP));
    }

    private static MethodNode method(ClassNode node, String name, String descriptor, int access) {
        List<MethodNode> found = node.methods.stream().filter(m -> m.name.equals(name) && m.desc.equals(descriptor)).toList();
        require(found.size() == 1, "Expected one setup method: " + name + descriptor);
        MethodNode method = found.getFirst();
        require(method.access == access && method.tryCatchBlocks.isEmpty(), "Unexpected setup access/exception structure: " + name);
        return method;
    }

    private static List<AbstractInsnNode> code(MethodNode method) {
        List<AbstractInsnNode> result = new ArrayList<>();
        for (AbstractInsnNode instruction : method.instructions) if (instruction.getOpcode() >= 0) result.add(instruction);
        return result;
    }

    private static boolean factory(AbstractInsnNode instruction) {
        return instruction instanceof InvokeDynamicInsnNode factory && factory.name.equals("create")
                && factory.desc.equals("()L" + PROVIDER + ";") && factory.bsm.equals(METAFACTORY);
    }

    private static boolean field(AbstractInsnNode instruction, String owner, String name, String descriptor) {
        return instruction instanceof FieldInsnNode field && field.getOpcode() == GETSTATIC
                && field.owner.equals(owner) && field.name.equals(name) && field.desc.equals(descriptor);
    }

    private static boolean call(AbstractInsnNode instruction, int opcode, String owner, String name, String descriptor) {
        return instruction instanceof MethodInsnNode call && call.getOpcode() == opcode && call.owner.equals(owner)
                && call.name.equals(name) && call.desc.equals(descriptor) && !call.itf;
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }
}
