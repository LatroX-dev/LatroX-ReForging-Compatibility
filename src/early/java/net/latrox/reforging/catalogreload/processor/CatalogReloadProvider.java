package net.latrox.reforging.catalogreload.processor;

import java.util.HexFormat;
import java.util.Map;
import java.util.Set;
import net.neoforged.neoforgespi.transformation.*;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.*;

/** Reuses Stellaris' native sync routine and narrows one JEMI visibility lookup. */
public final class CatalogReloadProvider implements ClassProcessorProvider, Opcodes {
    private static final String EVENTS = "org/exodusstudio/stellaris/common/events/Events";
    private static final String PLUGIN = "org/exodusstudio/stellaris/common/compats/jei/JEIPlugin";
    private static final String JEMI = "dev/emi/emi/jemi/JemiPlugin";
    private static final String ARCH = "dev/architectury/event/forge/EventHandlerImplCommon";
    private static final String FARM = "de/markusbordihn/easymobfarm/compat/jei/EasyMobFarmJeiPlugin";
    private static final String PLUGIN_MANAGER = "mezz/jei/library/recipes/PluginManager";
    private static final String HELPER = "net/latrox/reforging/catalogreload/CatalogReloadCompat";
    private static final String RECIPE_MANAGER = "mezz/jei/api/recipe/IRecipeManager";
    private static final String LOOKUP = "mezz/jei/api/recipe/IRecipeLookup";
    private static final String RECIPE_TYPE = "Lmezz/jei/api/recipe/types/IRecipeType;";
    private static final String PLAYER = "Lnet/minecraft/server/level/ServerPlayer;";
    private static final String SYNC = "dev/architectury/event/events/common/LifecycleEvent$DatapackSync";
    private static final String BRIDGE = "reforging$syncReloadedRecipes";
    public static final Map<String, String> HASHES = Map.of(
            EVENTS, "6c074f28d17207d822510d1bd95dfd57c26c692bfef30e480c9f7be0512d2957",
            PLUGIN, "0f1fb46c47bf3a0178089b94e112b88edcb914289049fe7d7f315df975a83345",
            JEMI, "4084ddd5ea01f2918a9001527fea5b2e1a12aaf252d682a31a057c54012e664c",
            ARCH, "9bafa7271f378a544f485a50c1d8602223b149d960f4e1bae6a949112f95b8f4",
            FARM, "df02e3549e5933ac4b2697eda4aed6e9399357c0c03040ffc7d6b7c101a78920",
            PLUGIN_MANAGER, "eb06262cd528731eb51e851ae138fa22a1cdfecf1d7a0f9f050fa5fb1e8fd1a8");
    // JEI 29.54.0.116 removes R8 shrinking while retaining the exact flatMap->distinct recipe stream.
    // PF-EMI 2.0.0+26.1.2 retains the exact JemiPlugin.register category lookup local and includeHidden().get() shape.
    public static final Map<String, Set<String>> REVIEWED_UPDATES = Map.of(
            PLUGIN_MANAGER, Set.of("d899709f6a820c62e2f8c92836805318e043454b9017723c53265587ba5a23de"),
            JEMI, Set.of("158790619a81032e345eec9f30b696e7dcf81e0c1609a5e2ed31b2bafacda6a2"));

    @Override public void createProcessors(Context context, Collector collector) { collector.add(new Processor()); }

    public static final class Processor implements ClassProcessor {
        @Override public ProcessorName name() { return new ProcessorName("reforging", "catalog_reload"); }
        @Override public Set<ProcessorName> runsBefore() { return Set.of(ClassProcessorIds.MIXIN); }
        @Override public Set<ProcessorName> runsAfter() {
            return Set.of(new ProcessorName("reforging", "emi_reload_lifecycle"));
        }
        @Override public boolean handlesClass(SelectionContext context) {
            String name = context.type().getInternalName();
            return !context.empty() && HASHES.containsKey(name)
                    && (name.equals(EVENTS) || name.equals(ARCH)
                        || net.neoforged.fml.loading.FMLEnvironment.getDist().isClient());
        }
        @Override public ComputeFlags processClass(TransformationContext context) {
            String actual = HexFormat.of().formatHex(context.initialSha256());
            require(HASHES.get(context.node().name).equals(actual)
                    || REVIEWED_UPDATES.getOrDefault(context.node().name, Set.of()).contains(actual),
                    "Review catalog reload compatibility after upstream update: " + context.node().name);
            if (context.node().name.equals(ARCH)) {
                context.audit("Verified native single-player/join versus all-player/reload sync flag");
                return ComputeFlags.NO_REWRITE;
            }
            rewrite(context.node());
            context.audit("Native recipe cache replay, reload sync and current-generation catalog visibility");
            return ComputeFlags.SIMPLE_REWRITE;
        }
    }

    public static void rewrite(ClassNode node) {
        require(HASHES.containsKey(node.name), "Unexpected catalog target");
        for (MethodNode method : node.methods) {
            require(!method.name.equals(BRIDGE), "Duplicate catalog transformation");
            for (AbstractInsnNode insn : method.instructions)
                if (insn instanceof MethodInsnNode call)
                    require(!call.owner.equals(HELPER), "Duplicate catalog transformation");
        }
        if (node.name.equals(EVENTS)) events(node);
        else if (node.name.equals(PLUGIN)) plugin(node);
        else if (node.name.equals(JEMI)) jemi(node);
        else if (node.name.equals(FARM)) farm(node);
        else if (node.name.equals(PLUGIN_MANAGER)) pluginManager(node);
    }

    private static void events(ClassNode node) {
        MethodNode init = method(node, "init", "()V");
        MethodNode nativeSync = method(node, "lambda$init$9", "(" + PLAYER + ")V");
        int packets = 0, joinReferences = 0;
        InvokeDynamicInsnNode joinFactory = null;
        for (AbstractInsnNode insn : nativeSync.instructions)
            if (insn instanceof MethodInsnNode call && call.owner.equals("dev/architectury/networking/NetworkManager")
                    && call.name.equals("sendToPlayer") && call.desc.equals("(" + PLAYER
                            + "Lnet/minecraft/network/protocol/common/custom/CustomPacketPayload;)V")) packets++;
        for (AbstractInsnNode insn : init.instructions)
            if (insn instanceof InvokeDynamicInsnNode indy)
                for (Object arg : indy.bsmArgs)
                    if (arg instanceof Handle h && h.getOwner().equals(EVENTS) && h.getName().equals(nativeSync.name)) {
                        joinFactory = indy; joinReferences++;
                    }
        require(packets == 4 && joinReferences == 1 && joinFactory != null, "Stellaris native four-packet join routine changed");
        require(joinFactory.name.equals("join") && joinFactory.desc.equals("()Ldev/architectury/event/events/common/PlayerEvent$PlayerJoin;"),
                "Stellaris initial-join subscription changed");
        AbstractInsnNode originalReturn = onlyReturn(init);
        String descriptor = "(" + PLAYER + "Z)V";
        MethodNode bridge = new MethodNode(ACC_PRIVATE | ACC_STATIC | ACC_SYNTHETIC, BRIDGE, descriptor, null, null);
        LabelNode skipJoin = new LabelNode();
        bridge.instructions.add(new VarInsnNode(ILOAD, 1));
        bridge.instructions.add(new JumpInsnNode(IFNE, skipJoin));
        bridge.instructions.add(new VarInsnNode(ALOAD, 0));
        bridge.instructions.add(new MethodInsnNode(INVOKESTATIC, EVENTS, nativeSync.name, nativeSync.desc, false));
        bridge.instructions.add(skipJoin);
        bridge.instructions.add(new FrameNode(F_SAME, 0, null, 0, null));
        bridge.instructions.add(new InsnNode(RETURN));
        bridge.maxLocals = 2; bridge.maxStack = 1;
        node.methods.add(bridge);
        InsnList code = new InsnList();
        code.add(new FieldInsnNode(GETSTATIC, "dev/architectury/event/events/common/LifecycleEvent", "DATAPACK_SYNC", "Ldev/architectury/event/Event;"));
        code.add(new InvokeDynamicInsnNode("sync", "()L" + SYNC + ";", joinFactory.bsm,
                Type.getMethodType(descriptor), new Handle(H_INVOKESTATIC, EVENTS, BRIDGE, descriptor, false), Type.getMethodType(descriptor)));
        code.add(new MethodInsnNode(INVOKEINTERFACE, "dev/architectury/event/Event", "register", "(Ljava/lang/Object;)V", true));
        init.instructions.insertBefore(originalReturn, code);
        init.maxStack = Math.max(init.maxStack, 2);
    }

    private static void plugin(ClassNode node) {
        MethodNode available = method(node, "onRuntimeAvailable", "(Lmezz/jei/api/runtime/IJeiRuntime;)V");
        MethodNode unavailable = method(node, "onRuntimeUnavailable", "()V");
        MethodNode reload = method(node, "reloadRecipes", "()V");
        available.instructions.insertBefore(onlyReturn(available),
                new MethodInsnNode(INVOKESTATIC, PLUGIN, "reloadRecipes", "()V", false));
        unavailable.instructions.insertBefore(onlyReturn(unavailable),
                new MethodInsnNode(INVOKESTATIC, HELPER, "clearRuntime", "()V", false));
        String[] caches = {"RocketStation", "FuelRefinery", "Electrolyzer", "Blender"};
        int calls = 0;
        for (AbstractInsnNode insn : reload.instructions.toArray())
            if (insn instanceof MethodInsnNode call && call.owner.equals(RECIPE_MANAGER)
                    && call.name.equals("addRecipes") && call.desc.equals("(" + RECIPE_TYPE + "Ljava/util/List;)V")) {
                if (calls < 4) {
                    AbstractInsnNode previous = previousCode(call);
                    require(previous instanceof MethodInsnNode cache
                            && cache.getOpcode() == INVOKESTATIC && cache.name.equals("get")
                            && cache.desc.equals("()Ljava/util/List;") && cache.owner.equals(
                                    "org/exodusstudio/stellaris/common/compats/recipe_cache/" + caches[calls] + "RecipeCache"),
                            "Stellaris synchronized cache source changed");
                    reload.instructions.set(call, new MethodInsnNode(INVOKESTATIC, HELPER,
                            "replaceRecipes", "(L" + RECIPE_MANAGER + ";" + RECIPE_TYPE + "Ljava/util/List;)V", false));
                }
                calls++;
            }
        require(calls == 5, "Stellaris native cache publish shape changed");
        reload.instructions.insertBefore(onlyReturn(reload),
                new MethodInsnNode(INVOKESTATIC, HELPER, "finishRefresh", "()V", false));
    }

    private static void jemi(ClassNode node) {
        MethodNode register = method(node, "register", "(Ldev/emi/emi/api/EmiRegistry;)V");
        int changed = 0;
        for (AbstractInsnNode insn : register.instructions.toArray())
            if (insn instanceof MethodInsnNode call && call.owner.equals(LOOKUP)
                    && call.name.equals("get") && call.desc.equals("()Ljava/util/stream/Stream;")) {
                AbstractInsnNode previous = previousCode(call);
                require(previous instanceof MethodInsnNode hidden && hidden.owner.equals(LOOKUP)
                        && hidden.name.equals("includeHidden") && hidden.desc.equals("()L" + LOOKUP + ";"),
                        "JEMI native includeHidden changed");
                AbstractInsnNode createCall = previousCode(previous);
                require(createCall instanceof MethodInsnNode create && create.owner.equals(RECIPE_MANAGER)
                        && create.name.equals("createRecipeLookup") && create.desc.equals("(" + RECIPE_TYPE + ")L" + LOOKUP + ";"),
                        "JEMI category recipe lookup changed");
                AbstractInsnNode type = previousCode(createCall);
                require(type instanceof VarInsnNode variable && variable.getOpcode() == ALOAD && variable.var == 8,
                        "JEMI recipe category local changed");
                register.instructions.insertBefore(call, new VarInsnNode(ALOAD, 8));
                register.instructions.set(call, new MethodInsnNode(INVOKESTATIC, HELPER, "currentRecipes",
                        "(L" + LOOKUP + ";" + RECIPE_TYPE + ")Ljava/util/stream/Stream;", false));
                changed++;
            }
        require(changed == 1, "Expected one generic JEMI recipe lookup");
        register.maxStack++;
    }

    private static void farm(ClassNode node) {
        for (String name : new String[]{"registerRecipes", "refreshMobFarmLootDisplays"}) {
            MethodNode method = method(node, name, name.equals("registerRecipes")
                    ? "(Lmezz/jei/api/registration/IRecipeRegistration;)V" : "()V");
            int found = 0;
            for (AbstractInsnNode insn : method.instructions.toArray())
                if (insn instanceof MethodInsnNode add && add.owner.equals("java/util/List")
                        && add.name.equals("addAll") && add.desc.equals("(Ljava/util/Collection;)Z")) {
                    AbstractInsnNode list = previousCode(add);
                    AbstractInsnNode field = previousCode(list);
                    require(list instanceof VarInsnNode load && load.getOpcode() == ALOAD
                            && load.var == (name.equals("registerRecipes") ? 2 : 1), "Native farm current-list local changed");
                    require(field instanceof FieldInsnNode tracking && tracking.owner.equals(FARM)
                            && tracking.name.equals("registeredLootDisplays") && tracking.desc.equals("Ljava/util/List;"),
                            "Native farm generation tracking changed");
                    AbstractInsnNode pop = add.getNext();
                    while (pop != null && pop.getOpcode() < 0) pop = pop.getNext();
                    require(pop != null && pop.getOpcode() == POP, "Native farm tracking return changed");
                    found++;
                }
            require(found == 1, "Expected one native farm generation assignment");
            // At method return the native tracked list also represents an empty replacement.
            boolean refresh = name.equals("refreshMobFarmLootDisplays");
            InsnList code = new InsnList();
            if (refresh) code.add(new FieldInsnNode(GETSTATIC, FARM, "jeiRuntime", "Lmezz/jei/api/runtime/IJeiRuntime;"));
            code.add(new FieldInsnNode(GETSTATIC, FARM, "registeredLootDisplays", "Ljava/util/List;"));
            code.add(new MethodInsnNode(INVOKESTATIC, HELPER, refresh ? "farmRefreshed" : "farmRegistered",
                    refresh ? "(Lmezz/jei/api/runtime/IJeiRuntime;Ljava/util/List;)V" : "(Ljava/util/List;)V", false));
            method.instructions.insertBefore(onlyReturn(method), code);
            method.maxStack = Math.max(method.maxStack, 2);
        }
        MethodNode unavailable = method(node, "onRuntimeUnavailable", "()V");
        unavailable.instructions.insertBefore(onlyReturn(unavailable), new MethodInsnNode(INVOKESTATIC, HELPER, "clearFarm", "()V", false));
    }

    private static void pluginManager(ClassNode node) {
        MethodNode recipes = method(node, "getRecipes", "(" + RECIPE_TYPE
                + "Lmezz/jei/library/recipes/collect/RecipeTypeData;Lmezz/jei/api/recipe/IFocusGroup;Z)Ljava/util/stream/Stream;");
        int found = 0;
        for (AbstractInsnNode insn : recipes.instructions.toArray())
            if (insn instanceof MethodInsnNode call && call.getOpcode() == INVOKEINTERFACE
                    && call.owner.equals("java/util/stream/Stream") && call.name.equals("distinct")
                    && call.desc.equals("()Ljava/util/stream/Stream;")) {
                AbstractInsnNode previous = previousCode(call);
                require(previous instanceof MethodInsnNode flatMap && flatMap.owner.equals("java/util/stream/Stream")
                        && flatMap.name.equals("flatMap")
                        && flatMap.desc.equals("(Ljava/util/function/Function;)Ljava/util/stream/Stream;"),
                        "Native JEI pre-distinct recipe stream changed");
                InsnList code = new InsnList();
                code.add(new VarInsnNode(ALOAD, 1));
                code.add(new MethodInsnNode(INVOKESTATIC, HELPER, "beforeDistinct",
                        "(Ljava/util/stream/Stream;" + RECIPE_TYPE + ")Ljava/util/stream/Stream;", false));
                recipes.instructions.insertBefore(call, code); found++;
            }
        require(found == 1, "Expected one native JEI recipe distinct stage");
        recipes.maxStack++;
    }

    private static MethodNode method(ClassNode node, String name, String desc) {
        return node.methods.stream().filter(m -> m.name.equals(name) && m.desc.equals(desc)).findFirst().orElseThrow();
    }
    private static AbstractInsnNode onlyReturn(MethodNode method) {
        AbstractInsnNode result = null;
        for (AbstractInsnNode insn : method.instructions) if (insn.getOpcode() == RETURN) {
            require(result == null, "Unexpected multiple returns in " + method.name); result = insn;
        }
        require(result != null, "Missing return in " + method.name); return result;
    }
    private static AbstractInsnNode previousCode(AbstractInsnNode insn) {
        do { insn = insn.getPrevious(); } while (insn != null && insn.getOpcode() < 0);
        return insn;
    }
    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }
}
