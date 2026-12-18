package net.latrox.reforging.hextalerecipes;

import java.util.HexFormat;
import java.util.Map;
import java.util.Set;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforgespi.transformation.*;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;

/** Keeps recipe discovery available without unlocking Hextale research or crafting. */
public final class HextaleRecipeVisibilityProvider implements ClassProcessorProvider, Opcodes {
    public static final String PLUGIN = "com/pockyl/hextale/compat/jei/HextaleJeiPlugin";
    public static final String HIDING = "com/pockyl/hextale/compat/jei/ResearchHiding";
    private static final String LOOKUP = "com/pockyl/hextale/compat/jei/JeiLookup";
    private static final String RUNTIME = "(Lmezz/jei/api/runtime/IJeiRuntime;)V";

    // Original Hextale 1.9.0 classes. Both the subscription site and the complete
    // display-only listener were reviewed; an unknown revision needs a new review.
    public static final Map<String, String> HASHES = Map.of(
            PLUGIN, "0c1f5962e65f048b9d2489f5e3523f6b43558d5178fac27aad326a0d0de68843",
            HIDING, "dedf2c8673e2d378783f4cfa795808e87874fae399d047a5dcfad866e0de6bb6");

    // 1.10.0 adds native category/content registrations and hides
    // Crystal Battery in its existing placeholder-removal block. The display-only ResearchHiding listener is byte-identical,
    // and its adjacent start(runtime)/JeiLookup.start(runtime) site is unchanged.
    public static final Map<String, Set<String>> REVIEWED_UPDATES = Map.of(
            PLUGIN, Set.of("1b13a9d329b7719a629cf279a7c4ed19be06acc021442d15e35728c6bb5e08eb"));

    @Override public void createProcessors(Context context, Collector collector) {
        collector.add(new Processor());
    }

    public static final class Processor implements ClassProcessor {
        @Override public ProcessorName name() {
            return new ProcessorName("reforging", "hextale_recipe_visibility");
        }
        @Override public Set<ProcessorName> runsBefore() {
            return Set.of(ClassProcessorIds.MIXIN);
        }
        @Override public boolean handlesClass(SelectionContext context) {
            return !context.empty() && FMLEnvironment.getDist().isClient()
                    && HASHES.containsKey(context.type().getInternalName());
        }
        @Override public ComputeFlags processClass(TransformationContext context) {
            verify(context.node().name, context.initialSha256());
            if (context.node().name.equals(HIDING)) {
                context.audit("Verified Hextale display-only research visibility listener; no server research changes");
                return ComputeFlags.NO_REWRITE;
            }
            rewrite(context.node());
            context.audit("Keep Hextale recipes visible in JEI/JEMI while retaining all research and crafting requirements");
            return ComputeFlags.SIMPLE_REWRITE;
        }
    }

    public static void verify(String name, byte[] hash) {
        String actual = HexFormat.of().formatHex(hash);
        require(actual.equals(HASHES.get(name))
                        || REVIEWED_UPDATES.getOrDefault(name, Set.of()).contains(actual),
                "Original Hextale class needs compatibility review: " + name);
    }

    public static void rewrite(ClassNode node) {
        require(node.name.equals(PLUGIN), "Unexpected Hextale recipe-visibility target");
        MethodNode available = null;
        int methods = 0;
        for (MethodNode method : node.methods) {
            if (method.name.equals("onRuntimeAvailable") && method.desc.equals(RUNTIME)) {
                require((method.access & ACC_PUBLIC) != 0 && (method.access & ACC_STATIC) == 0,
                        "Unexpected JEI runtime callback access");
                available = method;
                methods++;
            }
        }
        require(methods == 1, "Missing or duplicate JEI runtime callback");

        MethodInsnNode subscription = null;
        int subscriptions = 0, lookups = 0;
        for (MethodNode method : node.methods) {
            for (AbstractInsnNode instruction : method.instructions) {
                if (!(instruction instanceof MethodInsnNode call)) continue;
                if (call.owner.equals(HIDING) && call.name.equals("start")) {
                    require(method == available && call.getOpcode() == INVOKESTATIC
                                    && !call.itf && call.desc.equals(RUNTIME),
                            "Hextale visibility subscription moved or changed");
                    subscription = call;
                    subscriptions++;
                }
                if (method == available && call.owner.equals(LOOKUP) && call.name.equals("start")) {
                    require(call.getOpcode() == INVOKESTATIC && !call.itf && call.desc.equals(RUNTIME),
                            "Hextale recipe lookup initialization changed");
                    lookups++;
                }
            }
        }
        require(subscriptions == 1 && lookups == 1 && subscription != null,
                "Expected one visibility subscription and one preserved recipe lookup");
        require(argument(previousCode(subscription)) && argument(nextCode(subscription)),
                "Visibility subscription no longer consumes the JEI runtime argument");
        AbstractInsnNode following = nextCode(nextCode(subscription));
        require(following instanceof MethodInsnNode call && call.owner.equals(LOOKUP)
                        && call.name.equals("start") && call.desc.equals(RUNTIME),
                "Visibility subscription is no longer adjacent to preserved lookup initialization");

        // The original call consumes one reference and returns void. POP has the
        // identical stack effect, so existing frames and all other instructions
        // remain valid. Recipe/category registration, native placeholder removal,
        // JeiLookup and onRuntimeUnavailable cleanup are deliberately preserved.
        // Without start(), no research-driven hide listener is registered. No
        // research knowledge, server recipe check or crafting permission is edited.
        available.instructions.set(subscription, new InsnNode(POP));
    }

    private static boolean argument(AbstractInsnNode instruction) {
        return instruction instanceof VarInsnNode variable && variable.getOpcode() == ALOAD
                && variable.var == 1;
    }
    private static AbstractInsnNode previousCode(AbstractInsnNode instruction) {
        AbstractInsnNode previous = instruction == null ? null : instruction.getPrevious();
        while (previous != null && previous.getOpcode() < 0) previous = previous.getPrevious();
        return previous;
    }
    private static AbstractInsnNode nextCode(AbstractInsnNode instruction) {
        AbstractInsnNode next = instruction == null ? null : instruction.getNext();
        while (next != null && next.getOpcode() < 0) next = next.getNext();
        return next;
    }
    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalStateException("ReForging Hextale recipe visibility: " + message);
    }
}
