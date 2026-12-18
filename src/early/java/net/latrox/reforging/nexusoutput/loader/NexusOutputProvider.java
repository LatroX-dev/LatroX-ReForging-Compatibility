package net.latrox.reforging.nexusoutput.loader;

import java.util.HexFormat;
import java.util.Map;
import java.util.Set;
import net.neoforged.neoforgespi.transformation.*;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;

/** Adjust only the output accounting of two reviewed native block entities. */
public final class NexusOutputProvider implements ClassProcessorProvider, Opcodes {
    private static final String CRUSHER = "com/Infinity/Nexus/Mod/block/entity/CrusherBlockEntity";
    private static final String AUTO = "com/Infinity/Nexus/Mod/block/entity/CompactorAutoBlockEntity";
    private static final String RESULT = "net/minecraft/world/item/ItemStack";
    private static final String UTILS = "com/Infinity/Nexus/Core/utils/ItemStackHandlerUtils";
    private static final String HELPER = "net/latrox/reforging/nexusoutput/NexusOutput";
    private static final String HANDLER = "Lcom/Infinity/Nexus/Core/itemStackHandler/RestrictedItemStackHandler;";
    private static final String FITS = "(L" + RESULT + ";IILnet/minecraft/world/Container;)Z";
    private static final Map<String, String> DIGESTS = Map.of(
        CRUSHER, "f912e469bef00bcf7ae80ef266d3defd4af12f32435ce82e36d9514bc12c9ea0",
        AUTO, "fc1ad711afb26010e19c866fa95466e8b21cad6ec7d2dd5c2254a17a0127a997");

    @Override public void createProcessors(Context context, Collector collector) {
        collector.add(new ClassProcessor() {
            @Override public ProcessorName name() { return new ProcessorName("reforging", "nexus_machine_output"); }
            @Override public Set<ProcessorName> runsBefore() { return Set.of(ClassProcessorIds.MIXIN); }
            @Override public boolean handlesClass(SelectionContext ctx) {
                return !ctx.empty() && DIGESTS.containsKey(ctx.type().getInternalName());
            }
            @Override public ComputeFlags processClass(TransformationContext ctx) {
                ClassNode node = ctx.node();
                if (!DIGESTS.get(node.name).equals(HexFormat.of().formatHex(ctx.initialSha256()))) return ComputeFlags.NO_REWRITE;
                if (node.name.equals(CRUSHER)) patchCrusher(node); else patchCompactor(node);
                ctx.audit("Conserve native Nexus output stacks and honor recipe duplication settings");
                return ComputeFlags.COMPUTE_FRAMES;
            }
        });
    }
    private static MethodNode method(ClassNode n, String name, String desc) {
        return n.methods.stream().filter(m -> m.name.equals(name) && m.desc.equals(desc)).findFirst().orElseThrow();
    }
    private static MethodInsnNode call(MethodNode m, String owner, String name) {
        MethodInsnNode found = null;
        for (AbstractInsnNode i : m.instructions) if (i instanceof MethodInsnNode c && c.owner.equals(owner) && c.name.equals(name)) {
            if (found != null) throw new IllegalStateException("Ambiguous " + owner + "." + name);
            found = c;
        }
        if (found == null) throw new IllegalStateException("Missing " + owner + "." + name);
        return found;
    }
    private static AbstractInsnNode next(AbstractInsnNode node) {
        do { node = node.getNext(); } while (node != null && node.getOpcode() < 0);
        return node;
    }
    private static void require(boolean ok) {
        if (!ok) throw new IllegalStateException("Unexpected native Nexus output bytecode");
    }
    private static void patchCrusher(ClassNode n) {
        MethodNode bonus = method(n, "getDuplicationValue", "(ILjava/util/Optional;L" + RESULT + ";)I");
        var branch = (JumpInsnNode) next(call(bonus, "com/Infinity/Nexus/Mod/recipe/CrusherRecipes", "canDuplicate"));
        require(branch.getOpcode() == IFEQ);
        var stack = (VarInsnNode) next(branch.label);
        var count = (MethodInsnNode) next(stack);
        require(stack.getOpcode() == ALOAD && stack.var == 3 && count.owner.equals(RESULT) && count.name.equals("getCount"));
        // Native data explicitly disables the tier bonus. A result size greater than one is still a base quantity.
        bonus.instructions.remove(stack);
        bonus.instructions.set(count, new InsnNode(ICONST_0));

        MethodNode valid = method(n, "hasRecipe", "(Ljava/util/Optional;)Z");
        var item = call(valid, RESULT, "getItem");
        var one = next(call(valid, CRUSHER, "getDuplicationValue"));
        var add = next(one);
        require(one.getOpcode() == ICONST_1 && add.getOpcode() == IADD);
        valid.instructions.remove(item); // keep the original result stack, including components
        valid.instructions.remove(one);
        valid.instructions.remove(add);
        valid.instructions.set(call(valid, UTILS, "canInsertItemAndAmountIntoOutputSlot"),
                new MethodInsnNode(INVOKESTATIC, HELPER, "fits", FITS, false));
    }
    private static void patchCompactor(ClassNode n) {
        String craftDesc = "(Lnet/minecraft/world/level/Level;Ljava/util/Optional;)V";
        MethodNode tick = method(n, "tick", "(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)V");
        var finished = (JumpInsnNode) next(call(tick, AUTO, "hasProgressFinished"));
        require(finished.getOpcode() == IFNE && call(tick, AUTO, "craft").desc.equals(craftDesc));
        // A completed cycle waits for a compatible slot before consuming the 27 ingredients or its FE.
        AbstractInsnNode startCraft = next(finished.label);
        require(startCraft instanceof VarInsnNode load && load.getOpcode() == ALOAD && load.var == 0);
        InsnList check = new InsnList();
        check.add(new VarInsnNode(ALOAD, 4));
        check.add(new MethodInsnNode(INVOKEVIRTUAL, "java/util/Optional", "get", "()Ljava/lang/Object;", false));
        check.add(new TypeInsnNode(CHECKCAST, "net/minecraft/world/item/crafting/RecipeHolder"));
        check.add(new MethodInsnNode(INVOKEVIRTUAL, "net/minecraft/world/item/crafting/RecipeHolder", "value", "()Lnet/minecraft/world/item/crafting/Recipe;", false));
        String recipe = "com/Infinity/Nexus/Mod/recipe/CompactorRecipes";
        check.add(new TypeInsnNode(CHECKCAST, recipe));
        check.add(new MethodInsnNode(INVOKEVIRTUAL, recipe, "getResultItem", "()L" + RESULT + ";", false));
        check.add(new InsnNode(ICONST_0));
        check.add(new VarInsnNode(ALOAD, 0));
        check.add(new FieldInsnNode(GETFIELD, AUTO, "OUTPUT_SLOT", "I"));
        check.add(new VarInsnNode(ALOAD, 0));
        check.add(new FieldInsnNode(GETFIELD, AUTO, "itemHandler", HANDLER));
        check.add(new MethodInsnNode(INVOKESTATIC, HELPER, "fits", FITS, false));
        LabelNode room = new LabelNode();
        check.add(new JumpInsnNode(IFNE, room));
        check.add(new InsnNode(RETURN));
        check.add(room);
        tick.instructions.insertBefore(startCraft, check);
        MethodNode craft = method(n, "craft", craftDesc);
        craft.instructions.set(call(craft, UTILS, "setStackInSlot"), new MethodInsnNode(INVOKESTATIC, HELPER, "append",
                "(IL" + RESULT + ";Lnet/minecraft/world/Container;)V", false));
    }
}
