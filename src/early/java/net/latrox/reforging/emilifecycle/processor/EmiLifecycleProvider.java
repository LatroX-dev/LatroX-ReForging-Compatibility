package net.latrox.reforging.emilifecycle.processor;

import java.util.HexFormat;
import java.util.Map;
import java.util.Set;
import net.neoforged.neoforgespi.transformation.*;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;

/** Guarded overlay on the published 1.0.9 search-worker repair; no upstream archive edits. */
public final class EmiLifecycleProvider implements ClassProcessorProvider, Opcodes {
    private static final String EMI = "dev/emi/emi/";
    private static final String MANAGER = EMI + "runtime/EmiReloadManager";
    private static final String WORKER = MANAGER + "$ReloadWorker";
    private static final String STACK_LIST = EMI + "registry/EmiStackList";
    private static final String JEMI = EMI + "jemi/JemiPlugin";
    private static final String JEMI_RECIPE = EMI + "jemi/JemiRecipe";
    private static final String VANILLA = EMI + "VanillaPlugin";
    private static final String HELPER = "net/latrox/reforging/emilifecycle/EmiLifecycleCoordinator";
    private static final String MINECRAFT = "net/minecraft/client/Minecraft";
    private static final String LEVEL = "Lnet/minecraft/client/multiplayer/ClientLevel;";
    private static final String RUNTIME = "Lmezz/jei/api/runtime/IJeiRuntime;";
    private static final String BASE_UI = "net/latrox/reforging/emisearch/EmiSearchReloadCompat";
    private static final Set<String> CONTRACT_ONLY = Set.of(EMI + "registry/EmiRecipes$Worker",
            EMI + "registry/EmiRecipes$Manager", EMI + "search/EmiSearch");
    public static final Map<String, String> HASHES = Map.ofEntries(
            Map.entry(MANAGER, "090ff92eb671579c5b0cc04d67d3019d1c3713d9b88eafea9e324f1e1537c0fb"),
            Map.entry(WORKER, "3fa20d74c08a6da7b414afa6e16bc3cac6e85547f47535878a7bcfd28618f0c9"),
            Map.entry(STACK_LIST, "a46a9570ae95d3a12005f3f68bfe33326ebf207b73fecdb742729961c8cebb90"),
            Map.entry(EMI + "runtime/EmiTagKey", "c4398ac313ef2d545f2eeee8a1629867f77f1a75c0b57985537bd2fb64c715b6"),
            Map.entry(EMI + "api/stack/ItemEmiStack", "f962714e38ef41a6bd4494cb9b062a094fb4a98e8cb1bc5aeb34a7bcf105d57a"),
            Map.entry(EMI + "jemi/JemiUtil", "1728dd9e6c63815ee14ea7abdf8228a1e83c86fe34268cb38067b1db1543ba77"),
            Map.entry(EMI + "registry/EmiRecipes", "08b3d105b77ee6c2f214649d1cd1a49a681fa976aad5fbe59dc8a4f6191edda7"),
            Map.entry(EMI + "registry/EmiRecipes$Worker", "e568ece7e5fcab9b179f44ba13df8d15a9ec4904a5a0998b83287ba0a4feaa36"),
            Map.entry(EMI + "registry/EmiRecipes$Manager", "b1ab756d0565864cdb7e1c408f9db3b5605904e82477d49565d69558cb0c8a1c"),
            Map.entry(EMI + "search/EmiSearch", "3fd99ab486f8bb3ba6d4eb3daf4f75fe9a4e4e6786bd787d06cd8d89c61ff4c7"),
            Map.entry(JEMI, "4084ddd5ea01f2918a9001527fea5b2e1a12aaf252d682a31a057c54012e664c"),
            Map.entry(JEMI_RECIPE, "352e15820c41f2b251f9da74748ac9c0ffc51e88e12eaa8f2246496660c48d20"),
            Map.entry(VANILLA, "7acfeb4bb31038699516b7f0301db99a9479474b16e9ab89c7b63723364cbb4a"));
    // Reviewed PF-EMI 2.0.0+26.1.2 class hashes (EmiStackList, JemiUtil, EmiSearch match HASHES verbatim).
    public static final Map<String, Set<String>> REVIEWED_UPDATES = Map.ofEntries(
            Map.entry(MANAGER, Set.of("ed1bf4fe09527a46d5c442a87e558288acc95cb6cb793bcf90519a73c76ebeba")),
            Map.entry(WORKER, Set.of("44689c5df2055a3991a999ab016936e2814ed645c49e40cf8ed665d6362c9672")),
            Map.entry(EMI + "runtime/EmiTagKey", Set.of("ffed7094d8f80b2ede3e53e63aa5f9ee13e38984013a5842d67ebf869ab21800")),
            Map.entry(EMI + "api/stack/ItemEmiStack", Set.of("d614c7a0cc0e2c69e9e3f24049b6c26180dbea61131567b7e3ed7fa3718914ee")),
            Map.entry(EMI + "registry/EmiRecipes", Set.of("379e828fecc869a9c6dab0ec656a075784229a7e53660ce6ccc7e7dcdf4adc68")),
            Map.entry(EMI + "registry/EmiRecipes$Worker", Set.of("83ef3c7d0943076f88fcd1366f31f135e98d853cd3ca7c5af7536528472f4047")),
            Map.entry(EMI + "registry/EmiRecipes$Manager", Set.of("bc0bd22f25469b5ad12622c12efa2f0523377df127a7ff2bf678a3c370b49c0c")),
            Map.entry(JEMI, Set.of("158790619a81032e345eec9f30b696e7dcf81e0c1609a5e2ed31b2bafacda6a2")),
            Map.entry(JEMI_RECIPE, Set.of("edb6edcf26a3b70ce9017b795ec275ac72a08b3389294f865fd5ad696a23638c")),
            Map.entry(VANILLA, Set.of("08b8774959510fcf4e4aba05f3b32300adaca4a1ecce75d877a2aaf162f2ee01")));

    public static boolean isReviewedHash(String internalName, String sha256) {
        String expected = HASHES.get(internalName);
        return (expected != null && expected.equals(sha256))
                || REVIEWED_UPDATES.getOrDefault(internalName, Set.of()).contains(sha256);
    }

    @Override public void createProcessors(Context context, Collector collector) { collector.add(new Processor()); }

    public static final class Processor implements ClassProcessor {
        @Override public ProcessorName name() { return new ProcessorName("reforging", "emi_reload_lifecycle"); }
        @Override public Set<ProcessorName> runsBefore() { return Set.of(ClassProcessorIds.MIXIN); }
        @Override public Set<ProcessorName> runsAfter() {
            return Set.of(new ProcessorName("reforging", "emi_search_reload_thread"),
                    new ProcessorName("reforging", "jemi_layout_thread"));
        }
        @Override public boolean handlesClass(SelectionContext context) {
            return !context.empty() && HASHES.containsKey(context.type().getInternalName())
                    && net.neoforged.fml.loading.FMLEnvironment.getDist().isClient();
        }
        @Override public ComputeFlags processClass(TransformationContext context) {
            String actual = HexFormat.of().formatHex(context.initialSha256());
            require(isReviewedHash(context.node().name, actual),
                    "Review EMI lifecycle compatibility after upstream class update: " + context.node().name);
            if (CONTRACT_ONLY.contains(context.node().name)) {
                context.audit("Verified unchanged native EMI lifecycle contract");
                return ComputeFlags.NO_REWRITE;
            }
            rewrite(context.node());
            context.audit("Generation-scoped EMI reload work; serialized ownership and reviewed lifecycle reads");
            return ComputeFlags.SIMPLE_REWRITE;
        }
    }

    public static void rewrite(ClassNode node) {
        require(HASHES.containsKey(node.name), "Unexpected lifecycle target " + node.name);
        if (CONTRACT_ONLY.contains(node.name)) return;
        // A second application must fail before changing anything.
        for (MethodNode method : node.methods) for (AbstractInsnNode insn : method.instructions)
            if (insn instanceof MethodInsnNode call && call.owner.equals(HELPER))
                throw new IllegalStateException("Duplicate EMI lifecycle transformation");
        if (node.name.equals(MANAGER)) {
            starter(method(node, "clear", "()V"), true);
            starter(method(node, "reload", "()V"), false);
            node.fields.stream().filter(f -> f.name.equals("thread") && f.desc.equals("Ljava/lang/Thread;"))
                    .findFirst().orElseThrow().access |= ACC_VOLATILE;
            for (String name : Set.of("reloadTags", "reloadRecipes")) {
                MethodNode gate = method(node, name, "()V");
                int ready = 0;
                for (AbstractInsnNode insn : gate.instructions.toArray())
                    if (insn instanceof MethodInsnNode call && call.owner.equals(MANAGER)
                            && call.name.equals("reload") && call.desc.equals("()V")) {
                        gate.instructions.insertBefore(call, call("resourcesReady", "()V")); ready++;
                    }
                require(ready == 1, "Native resource readiness gate changed");
            }
        } else if (node.name.equals(WORKER)) {
            worker(node);
        } else if (node.name.equals(STACK_LIST)) {
            MethodNode reload = method(node, "reload", "()V");
            int submitted = 0;
            for (AbstractInsnNode insn : reload.instructions.toArray())
                if (insn instanceof MethodInsnNode call && call.owner.equals(MINECRAFT)
                        && call.name.equals("submit") && call.getOpcode() == INVOKEVIRTUAL
                        && call.desc.equals("(Ljava/util/function/Supplier;)Ljava/util/concurrent/CompletableFuture;")) {
                    AbstractInsnNode next = nextCode(call);
                    require(next instanceof MethodInsnNode join && join.owner.equals("java/util/concurrent/CompletableFuture")
                            && join.name.equals("join") && join.desc.equals("()Ljava/lang/Object;")
                            && join.getOpcode() == INVOKEVIRTUAL, "Native creative-group wait changed");
                    reload.instructions.set(call, call("loadCreativeGroups",
                            "(L" + MINECRAFT + ";Ljava/util/function/Supplier;)Ljava/lang/Object;"));
                    reload.instructions.remove(next);
                    submitted++;
                }
            require(submitted == 1, "Expected exactly one native creative-group submit/join");
            require(redirectLevelReads(node) == 1, "StackList world parameter read changed");
            int players = 0;
            for (AbstractInsnNode insn : reload.instructions.toArray())
                if (insn instanceof FieldInsnNode field && field.getOpcode() == GETFIELD
                        && field.owner.equals(MINECRAFT) && field.name.equals("player")
                        && field.desc.equals("Lnet/minecraft/client/player/LocalPlayer;")) {
                    reload.instructions.set(field, call("player", "(L" + MINECRAFT + ";)Lnet/minecraft/client/player/LocalPlayer;"));
                    players++;
                }
            require(players == 1, "StackList player parameter read changed");
        } else if (node.name.equals(JEMI)) {
            jemi(node);
        } else if (node.name.equals(JEMI_RECIPE)) {
            jemiRecipe(node);
        } else if (node.name.equals(VANILLA)) {
            // Native per-recipe recovery must not turn generation cancellation into
            // thousands of reported broken recipes and continue using an old runtime.
            int guarded = 0;
            for (MethodNode method : node.methods) if (!method.tryCatchBlocks.isEmpty()) {
                require(Set.of("register", "addRepair", "safely", "addRecipeSafe").contains(method.name),
                        "Native vanilla recovery boundary changed");
                rethrowSignals(method); method.maxStack += 2; guarded++;
            }
            require(guarded == 5, "Expected five native vanilla recovery methods");
        } else if (node.name.equals(EMI + "registry/EmiRecipes")) {
            MethodNode setter = method(node, "setWorker", "(Ldev/emi/emi/registry/EmiRecipes$Worker;)V");
            int starts = 0;
            for (AbstractInsnNode insn : setter.instructions.toArray())
                if (insn instanceof MethodInsnNode call && call.owner.equals("java/lang/Thread")
                        && call.name.equals("start") && call.desc.equals("()V") && call.getOpcode() == INVOKEVIRTUAL) {
                    setter.instructions.set(call, call("runRecipeIndex", "(Ljava/lang/Thread;)V")); starts++;
                }
            require(starts == 1, "Recipe index worker starter changed");
        } else {
            int levels = redirectLevelReads(node);
            int runtimes = redirectRuntimeReads(node, false);
            if (node.name.equals(EMI + "runtime/EmiTagKey")) require(levels == 1 && runtimes == 0, "EmiTagKey shape");
            if (node.name.equals(EMI + "api/stack/ItemEmiStack")) require(levels == 2 && runtimes == 0, "ItemEmiStack shape");
            if (node.name.equals(EMI + "jemi/JemiUtil")) require(levels == 0 && runtimes == 7, "JemiUtil shape");
        }
    }

    private static void starter(MethodNode method, boolean clear) {
        method.access |= ACC_SYNCHRONIZED;
        method.instructions.clear();
        method.tryCatchBlocks.clear();
        if (method.localVariables != null) method.localVariables.clear();
        method.visibleLocalVariableAnnotations = null;
        method.invisibleLocalVariableAnnotations = null;
        method.instructions.add(new InsnNode(clear ? ICONST_1 : ICONST_0));
        method.instructions.add(new TypeInsnNode(NEW, WORKER));
        method.instructions.add(new InsnNode(DUP));
        method.instructions.add(new MethodInsnNode(INVOKESPECIAL, WORKER, "<init>", "()V", false));
        method.instructions.add(call("request", "(ZLjava/lang/Runnable;)V"));
        method.instructions.add(new InsnNode(RETURN));
        method.maxStack = 4;
        method.maxLocals = 0;
    }

    private static void worker(ClassNode node) {
        MethodNode run = method(node, "run", "()V");
        int ui = 0, status = 0, statusZero = 0, statusDone = 0, statusFail = 0, thread = 0, loop = 0, recalculate = 0, search = 0, checkpoints = 0;
        for (AbstractInsnNode insn : run.instructions.toArray()) {
            if (insn instanceof FieldInsnNode field && field.owner.equals(MANAGER)) {
                if (field.getOpcode() == PUTSTATIC && field.name.equals("status")) {
                    AbstractInsnNode prev = previousCode(field);
                    int op = prev == null ? -1 : prev.getOpcode();
                    if (op == ICONST_0) statusZero++;
                    else if (op == ICONST_2) statusDone++;
                    else if (op == ICONST_M1) statusFail++;
                    else throw new IllegalStateException("Unexpected EMI reload status constant opcode: " + op);
                    run.instructions.set(field, call("publishStatus", "(I)V")); status++;
                } else if (field.getOpcode() == PUTSTATIC && field.name.equals("thread")) {
                    run.instructions.set(field, new InsnNode(POP)); thread++;
                } else if (field.getOpcode() == GETSTATIC && field.name.equals("restart")
                        && nextCode(field) instanceof JumpInsnNode jump && jump.getOpcode() == IFNE) {
                    // The serial coordinator owns retries and subsequent generations.
                    run.instructions.set(field, new InsnNode(ICONST_0)); loop++;
                }
            } else if (insn instanceof MethodInsnNode call) {
                if (call.owner.equals(BASE_UI) && call.name.equals("update")) {
                    require(call.getOpcode() == INVOKESTATIC
                            && call.desc.equals("(Ldev/emi/emi/screen/widget/EmiSearchWidget;)V"), "Base UI call changed");
                    call.owner = HELPER; call.name = "updateWidget"; ui++;
                } else if (call.owner.equals(EMI + "screen/EmiScreenManager") && call.name.equals("forceRecalculate")) {
                    // Included in the generation-checked render-thread task above.
                    require(call.desc.equals("()V"), "Recalculate descriptor changed");
                    call.owner = HELPER; call.name = "checkpoint"; recalculate++;
                } else if (call.owner.equals(EMI + "search/EmiSearch") && call.name.equals("bake") && call.desc.equals("()V")) {
                    call.owner = HELPER; call.name = "bakeSearch"; search++;
                }
                if ((call.owner.equals(MANAGER) && call.name.equals("step"))
                        || call.owner.equals(EMI + "api/EmiPlugin")
                        || (call.owner.equals("java/util/function/Consumer") && call.name.equals("accept"))
                        || Set.of(EMI + "registry/EmiStackList", EMI + "registry/EmiRecipes", EMI + "registry/EmiTags",
                                  EMI + "bom/BoM", EMI + "runtime/EmiPersistentData", EMI + "search/EmiSearch")
                                .contains(call.owner)) {
                    run.instructions.insertBefore(call, call("checkpoint", "()V")); checkpoints++;
                }
            }
        }
        boolean validStatus = (status == 2 && statusZero == 0 || status == 4 && statusZero == 2)
                && statusDone == 1 && statusFail == 1;
        require(ui == 1 && validStatus && thread == 1 && loop == 1 && recalculate == 1 && search == 1,
                "Native worker/base-1.0.9 repair shape changed");
        require(checkpoints >= 20, "Missing native reload phase boundaries");
        require(redirectLevelReads(node) == 1, "Worker world check changed");
        rethrowSignals(run);
        run.maxStack += 2;
    }

    private static void jemi(ClassNode node) {
        require(redirectRuntimeReads(node, true) > 10, "JEMI runtime accesses changed");
        MethodNode unavailable = method(node, "onRuntimeUnavailable", "()V");
        unavailable.instructions.insert(call("invalidate", "()V"));
        MethodNode available = method(node, "onRuntimeAvailable", "(" + RUNTIME + ")V");
        int returns = 0;
        for (AbstractInsnNode insn : available.instructions.toArray()) if (insn.getOpcode() == RETURN) {
            available.instructions.insertBefore(insn, call("runtimeAvailable", "()V")); returns++;
        }
        require(returns == 1, "JEMI runtime callback changed");
        for (MethodNode method : node.methods) { rethrowSignals(method); method.maxStack += 2; }
    }

    private static void jemiRecipe(ClassNode node) {
        MethodNode constructor = method(node, "<init>", "(Ldev/emi/emi/api/recipe/EmiRecipeCategory;Lmezz/jei/api/recipe/category/IRecipeCategory;Ljava/lang/Object;)V");
        int layouts = 0, runtimes = 0;
        for (AbstractInsnNode insn : constructor.instructions.toArray()) {
            if (insn instanceof MethodInsnNode call && call.owner.equals("net/latrox/reforging/viewer/JemiLayoutCompat")
                    && call.name.equals("setRecipe")) {
                require(call.getOpcode() == INVOKESTATIC && call.desc.equals("(Lmezz/jei/api/recipe/category/IRecipeCategory;Lmezz/jei/api/gui/builder/IRecipeLayoutBuilder;Ljava/lang/Object;Lmezz/jei/api/recipe/IFocusGroup;)V"),
                        "Base 1.0.9 JEI layout call changed");
                call.owner = HELPER; call.name = "setRecipeLayout"; layouts++;
            } else if (insn instanceof FieldInsnNode field && field.getOpcode() == GETSTATIC
                    && field.owner.equals(JEMI) && field.name.equals("runtime") && field.desc.equals(RUNTIME)) {
                constructor.instructions.set(field, call("runtime", "()" + RUNTIME)); runtimes++;
            }
        }
        require(layouts == 1 && runtimes == 1, "Expected baseline JEI layout and constructor runtime read");
    }

    private static int redirectLevelReads(ClassNode node) {
        int count = 0;
        for (MethodNode method : node.methods) for (AbstractInsnNode insn : method.instructions.toArray())
            if (insn instanceof FieldInsnNode field && field.getOpcode() == GETFIELD
                    && field.owner.equals(MINECRAFT) && field.name.equals("level") && field.desc.equals(LEVEL)) {
                method.instructions.set(field, call("level", "(L" + MINECRAFT + ";)" + LEVEL)); count++;
            }
        return count;
    }

    private static int redirectRuntimeReads(ClassNode node, boolean awaitFirst) {
        int count = 0, awaited = 0;
        for (MethodNode method : node.methods) for (AbstractInsnNode insn : method.instructions.toArray())
            if (insn instanceof FieldInsnNode field && field.getOpcode() == GETSTATIC
                    && field.owner.equals(JEMI) && field.name.equals("runtime") && field.desc.equals(RUNTIME)) {
                boolean await = awaitFirst && method.name.equals("register") && method.desc.equals("(Ldev/emi/emi/api/EmiRegistry;)V") && awaited == 0;
                if (await) awaited++;
                method.instructions.set(field, call(await ? "awaitRuntime" : "runtime", "()" + RUNTIME)); count++;
            }
        if (awaitFirst) require(awaited == 1, "Missing JEMI runtime wait");
        return count;
    }

    private static void rethrowSignals(MethodNode method) {
        Set<LabelNode> handled = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        for (TryCatchBlockNode block : method.tryCatchBlocks) {
            if (block.type == null || !handled.add(block.handler)) continue;
            InsnList code = new InsnList();
            code.add(new InsnNode(DUP));
            code.add(call("rethrowControlSignal", "(Ljava/lang/Throwable;)V"));
            method.instructions.insertBefore(nextCode(block.handler), code);
        }
    }

    private static AbstractInsnNode nextCode(AbstractInsnNode insn) {
        do { insn = insn.getNext(); } while (insn != null && insn.getOpcode() < 0);
        return insn;
    }
    private static AbstractInsnNode previousCode(AbstractInsnNode insn) {
        do { insn = insn.getPrevious(); } while (insn != null && insn.getOpcode() < 0);
        return insn;
    }
    private static MethodInsnNode call(String name, String desc) { return new MethodInsnNode(INVOKESTATIC, HELPER, name, desc, false); }
    private static MethodNode method(ClassNode node, String name, String desc) {
        return node.methods.stream().filter(m -> m.name.equals(name) && m.desc.equals(desc)).findFirst().orElseThrow();
    }
    private static void require(boolean condition, String message) { if (!condition) throw new IllegalStateException(message); }
}
