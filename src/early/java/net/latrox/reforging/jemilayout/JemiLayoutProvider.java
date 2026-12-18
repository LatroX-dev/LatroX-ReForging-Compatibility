package net.latrox.reforging.jemilayout;

import java.util.HexFormat;
import java.util.Set;
import net.neoforged.neoforgespi.transformation.*;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;

/** Exact JEMI layout and JEI 29 compatibility repairs; upstream archives and recipe data stay intact. */
public final class JemiLayoutProvider implements ClassProcessorProvider, Opcodes {
    public static final String TARGET = "dev/emi/emi/jemi/JemiRecipe";
    public static final String HASH = "352e15820c41f2b251f9da74748ac9c0ffc51e88e12eaa8f2246496660c48d20";
    // Reviewed SEMI 1.1.24 baseline and PF-EMI 2.0.0+26.1.2 JemiRecipe constructor shape.
    public static final Set<String> REVIEWED_HASHES = Set.of(
            HASH,
            "edb6edcf26a3b70ce9017b795ec275ac72a08b3389294f865fd5ad696a23638c");
    public static final String CATEGORY = "mezz/jei/api/recipe/category/IRecipeCategory";
    public static final String LAYOUT = "(Lmezz/jei/api/gui/builder/IRecipeLayoutBuilder;Ljava/lang/Object;Lmezz/jei/api/recipe/IFocusGroup;)V";
    public static final String HELPER = "net/latrox/reforging/viewer/JemiLayoutCompat";

    // PF-EMI 2.0.0+26.1.2 JEI 29 JEMI slot-alignment & mutable tooltip-line compatibility.
    public static final String SLOT_BUILDER = "dev/emi/emi/jemi/impl/JemiRecipeSlotBuilder";
    public static final String SLOT_BUILDER_PFEMI_HASH = "bc5aaeb3c07e0e1f998bef8ef2ae46fedead5557bffdbde38724fbba08b346f9";
    public static final String SLOT_SET_POS_DESC =
            "(IIIILmezz/jei/api/gui/placement/HorizontalAlignment;Lmezz/jei/api/gui/placement/VerticalAlignment;)Lmezz/jei/api/gui/builder/IRecipeSlotBuilder;";
    public static final String PLACEABLE_SET_POS_DESC =
            "(IIIILmezz/jei/api/gui/placement/HorizontalAlignment;Lmezz/jei/api/gui/placement/VerticalAlignment;)Lmezz/jei/api/gui/placement/IPlaceable;";

    public static final String TOOLTIP_BUILDER = "dev/emi/emi/jemi/impl/JemiTooltipBuilder";
    public static final String TOOLTIP_BUILDER_PFEMI_HASH = "83c4dd75af9f2707dea7148b16ed1a13bb4046a2e8c0096b5ff39b7c7522047b";

    @Override
    public void createProcessors(Context context, Collector collector) {
        collector.add(new Processor());
        collector.add(new SlotBuilderProcessor());
        collector.add(new TooltipBuilderProcessor());
    }

    public static final class Processor implements ClassProcessor {
        @Override public ProcessorName name() { return new ProcessorName("reforging", "jemi_layout_thread"); }
        @Override public Set<ProcessorName> runsBefore() { return Set.of(ClassProcessorIds.MIXIN); }
        @Override public boolean handlesClass(SelectionContext context) {
            return !context.empty() && TARGET.equals(context.type().getInternalName())
                    && net.neoforged.fml.loading.FMLEnvironment.getDist().isClient();
        }
        @Override public ComputeFlags processClass(TransformationContext context) {
            verify(context.initialSha256());
            rewrite(context.node());
            context.audit("Prepare ALI trading and Occultism ritual layouts on the render thread; every other category unchanged");
            org.slf4j.LoggerFactory.getLogger("ReForgingJemiLayout").info(
                    "[REFORGING] Applied exact JEMI render-thread layout repair: " + context.node().name);
            return ComputeFlags.SIMPLE_REWRITE;
        }
    }

    public static final class SlotBuilderProcessor implements ClassProcessor {
        @Override public ProcessorName name() { return new ProcessorName("reforging", "jemi_slot_position"); }
        @Override public Set<ProcessorName> runsBefore() { return Set.of(ClassProcessorIds.MIXIN); }
        @Override public boolean handlesClass(SelectionContext context) {
            return !context.empty() && SLOT_BUILDER.equals(context.type().getInternalName())
                    && net.neoforged.fml.loading.FMLEnvironment.getDist().isClient();
        }
        @Override public ComputeFlags processClass(TransformationContext context) {
            ClassNode node = context.node();
            if (hasAlignedSetPosition(node)) {
                return ComputeFlags.NO_REWRITE;
            }
            String actual = HexFormat.of().formatHex(context.initialSha256());
            if (!SLOT_BUILDER_PFEMI_HASH.equals(actual)) {
                context.audit("Unreviewed JemiRecipeSlotBuilder without aligned setPosition: " + actual);
                return ComputeFlags.NO_REWRITE;
            }
            rewriteSlotBuilder(node);
            context.audit("Added missing JEI 29 aligned setPosition overload to PF-EMI JemiRecipeSlotBuilder");
            org.slf4j.LoggerFactory.getLogger("ReForgingJemiLayout").info(
                    "[REFORGING] Applied exact PF-EMI JemiRecipeSlotBuilder aligned setPosition repair: " + node.name);
            return ComputeFlags.COMPUTE_FRAMES;
        }
    }

    public static final class TooltipBuilderProcessor implements ClassProcessor {
        @Override public ProcessorName name() { return new ProcessorName("reforging", "jemi_tooltip_lines"); }
        @Override public Set<ProcessorName> runsBefore() { return Set.of(ClassProcessorIds.MIXIN); }
        @Override public boolean handlesClass(SelectionContext context) {
            return !context.empty() && TOOLTIP_BUILDER.equals(context.type().getInternalName())
                    && net.neoforged.fml.loading.FMLEnvironment.getDist().isClient();
        }
        @Override public ComputeFlags processClass(TransformationContext context) {
            String actual = HexFormat.of().formatHex(context.initialSha256());
            if (!TOOLTIP_BUILDER_PFEMI_HASH.equals(actual)) {
                return ComputeFlags.NO_REWRITE;
            }
            rewriteTooltipBuilder(context.node());
            context.audit("Returned mutable ArrayList copy from PF-EMI JemiTooltipBuilder.getLines() for JEI tooltip callbacks");
            org.slf4j.LoggerFactory.getLogger("ReForgingJemiLayout").info(
                    "[REFORGING] Applied exact PF-EMI JemiTooltipBuilder mutable getLines repair: " + context.node().name);
            return ComputeFlags.COMPUTE_MAXS;
        }
    }

    public static void verify(byte[] hash) {
        if (!REVIEWED_HASHES.contains(HexFormat.of().formatHex(hash)))
            throw new IllegalStateException("Review ReForging JEMI layout repair after upstream class update");
    }

    public static void rewrite(ClassNode node) {
        if (!TARGET.equals(node.name)) throw new IllegalArgumentException(node.name);
        var ctor = node.methods.stream().filter(m -> m.name.equals("<init>") && m.desc.equals(
                "(Ldev/emi/emi/api/recipe/EmiRecipeCategory;L" + CATEGORY + ";Ljava/lang/Object;)V")).findFirst().orElseThrow();
        int matches = 0;
        for (var instruction : ctor.instructions) {
            if (instruction instanceof MethodInsnNode call && call.getOpcode() == INVOKEINTERFACE
                    && call.owner.equals(CATEGORY) && call.name.equals("setRecipe") && call.desc.equals(LAYOUT)) {
                call.setOpcode(INVOKESTATIC);
                call.owner = HELPER;
                call.desc = "(L" + CATEGORY + ";" + LAYOUT.substring(1);
                call.itf = false;
                matches++;
            }
        }
        if (matches != 1) throw new IllegalStateException("Expected exactly one native JEMI constructor layout call, found " + matches);
    }

    public static boolean hasAlignedSetPosition(ClassNode node) {
        return node.methods.stream().anyMatch(m -> m.name.equals("setPosition") && m.desc.equals(SLOT_SET_POS_DESC));
    }

    public static void rewriteSlotBuilder(ClassNode node) {
        if (!SLOT_BUILDER.equals(node.name)) throw new IllegalArgumentException(node.name);
        if (hasAlignedSetPosition(node)) {
            throw new IllegalStateException("JemiRecipeSlotBuilder already defines aligned setPosition");
        }
        boolean hasBase = node.methods.stream().anyMatch(m -> m.name.equals("setPosition")
                && m.desc.equals("(II)Lmezz/jei/api/gui/builder/IRecipeSlotBuilder;"));
        boolean hasDims = node.methods.stream().anyMatch(m -> m.name.equals("getWidth") && m.desc.equals("()I"))
                && node.methods.stream().anyMatch(m -> m.name.equals("getHeight") && m.desc.equals("()I"));
        if (!hasBase || !hasDims) {
            throw new IllegalStateException("Unexpected JemiRecipeSlotBuilder layout methods");
        }

        // public IRecipeSlotBuilder setPosition(int xPos, int yPos, int areaW, int areaH, HorizontalAlignment h, VerticalAlignment v)
        MethodNode aligned = new MethodNode(ACC_PUBLIC, "setPosition", SLOT_SET_POS_DESC, null, null);
        InsnList insns = aligned.instructions;
        LabelNode hNull = new LabelNode();
        LabelNode hDone = new LabelNode();
        LabelNode vNull = new LabelNode();
        LabelNode vDone = new LabelNode();

        // receiver = this
        insns.add(new VarInsnNode(ALOAD, 0));
        // x = xPos + (h != null ? h.getXPos(areaW, this.getWidth()) : 0)
        insns.add(new VarInsnNode(ILOAD, 1));
        insns.add(new VarInsnNode(ALOAD, 5));
        insns.add(new JumpInsnNode(IFNULL, hNull));
        insns.add(new VarInsnNode(ALOAD, 5));
        insns.add(new VarInsnNode(ILOAD, 3));
        insns.add(new VarInsnNode(ALOAD, 0));
        insns.add(new MethodInsnNode(INVOKEVIRTUAL, SLOT_BUILDER, "getWidth", "()I", false));
        insns.add(new MethodInsnNode(INVOKEVIRTUAL, "mezz/jei/api/gui/placement/HorizontalAlignment", "getXPos", "(II)I", false));
        insns.add(new JumpInsnNode(GOTO, hDone));
        insns.add(hNull);
        insns.add(new InsnNode(ICONST_0));
        insns.add(hDone);
        insns.add(new InsnNode(IADD));

        // y = yPos + (v != null ? v.getYPos(areaH, this.getHeight()) : 0)
        insns.add(new VarInsnNode(ILOAD, 2));
        insns.add(new VarInsnNode(ALOAD, 6));
        insns.add(new JumpInsnNode(IFNULL, vNull));
        insns.add(new VarInsnNode(ALOAD, 6));
        insns.add(new VarInsnNode(ILOAD, 4));
        insns.add(new VarInsnNode(ALOAD, 0));
        insns.add(new MethodInsnNode(INVOKEVIRTUAL, SLOT_BUILDER, "getHeight", "()I", false));
        insns.add(new MethodInsnNode(INVOKEVIRTUAL, "mezz/jei/api/gui/placement/VerticalAlignment", "getYPos", "(II)I", false));
        insns.add(new JumpInsnNode(GOTO, vDone));
        insns.add(vNull);
        insns.add(new InsnNode(ICONST_0));
        insns.add(vDone);
        insns.add(new InsnNode(IADD));

        insns.add(new MethodInsnNode(INVOKEVIRTUAL, SLOT_BUILDER, "setPosition", "(II)Lmezz/jei/api/gui/builder/IRecipeSlotBuilder;", false));
        insns.add(new InsnNode(ARETURN));
        node.methods.add(aligned);

        if (node.methods.stream().noneMatch(m -> m.name.equals("setPosition") && m.desc.equals(PLACEABLE_SET_POS_DESC))) {
            MethodNode bridge = new MethodNode(ACC_PUBLIC | ACC_BRIDGE | ACC_SYNTHETIC, "setPosition", PLACEABLE_SET_POS_DESC, null, null);
            bridge.instructions.add(new VarInsnNode(ALOAD, 0));
            bridge.instructions.add(new VarInsnNode(ILOAD, 1));
            bridge.instructions.add(new VarInsnNode(ILOAD, 2));
            bridge.instructions.add(new VarInsnNode(ILOAD, 3));
            bridge.instructions.add(new VarInsnNode(ILOAD, 4));
            bridge.instructions.add(new VarInsnNode(ALOAD, 5));
            bridge.instructions.add(new VarInsnNode(ALOAD, 6));
            bridge.instructions.add(new MethodInsnNode(INVOKEVIRTUAL, SLOT_BUILDER, "setPosition", SLOT_SET_POS_DESC, false));
            bridge.instructions.add(new InsnNode(ARETURN));
            node.methods.add(bridge);
        }
    }

    public static void rewriteTooltipBuilder(ClassNode node) {
        if (!TOOLTIP_BUILDER.equals(node.name)) throw new IllegalArgumentException(node.name);
        MethodNode getLines = node.methods.stream()
                .filter(m -> m.name.equals("getLines") && m.desc.equals("()Ljava/util/List;"))
                .findFirst().orElseThrow();
        int matches = 0;
        for (AbstractInsnNode insn : getLines.instructions.toArray()) {
            if (insn instanceof MethodInsnNode call
                    && call.getOpcode() == INVOKEINTERFACE
                    && call.owner.equals("java/util/stream/Stream")
                    && call.name.equals("toList")
                    && call.desc.equals("()Ljava/util/List;")) {
                AbstractInsnNode next = call.getNext();
                if (next instanceof TypeInsnNode tn && tn.getOpcode() == NEW && "java/util/ArrayList".equals(tn.desc)) {
                    throw new IllegalStateException("Duplicate JemiTooltipBuilder.getLines rewrite");
                }
                InsnList wrap = new InsnList();
                wrap.add(new TypeInsnNode(NEW, "java/util/ArrayList"));
                wrap.add(new InsnNode(DUP_X1));
                wrap.add(new InsnNode(SWAP));
                wrap.add(new MethodInsnNode(INVOKESPECIAL, "java/util/ArrayList", "<init>", "(Ljava/util/Collection;)V", false));
                getLines.instructions.insert(call, wrap);
                matches++;
            }
        }
        if (matches != 1) {
            throw new IllegalStateException("Expected exactly one Stream.toList() in JemiTooltipBuilder.getLines(), found " + matches);
        }
    }
}
