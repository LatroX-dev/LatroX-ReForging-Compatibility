package net.latrox.reforging.clientedge;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Set;
import net.neoforged.neoforgespi.transformation.*;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.*;

/**
 * Restores full item hover tooltips on embedded quest recipe views in Embers Questing:
 * <ol>
 *   <li>LDLib2 {@code ModularUIWidget.extractRenderState} creates {@code UIEvent("hoverTooltips")}
 *       without populating {@code event.x} / {@code event.y}, leaving both at {@code 0.0f}.
 *       Embers Questing's {@code RecipeElement} converts {@code (event.x, event.y)} into local
 *       recipe coordinates, which always land at negative offsets and miss every slot. Injecting
 *       {@code event.x = (float) mouseX; event.y = (float) mouseY;} restores slot hit-testing for
 *       every embedded recipe (vanilla crafting, JEI, and modded categories).</li>
 *   <li>LDLib2 {@code UIElement.collectHoverTooltips} likewise dispatches {@code "hoverTooltips"}
 *       with {@code (0, 0)}; populating {@code event.x/y} from {@code modularUI.getLastMouseX/Y()}
 *       guards direct callers too.</li>
 *   <li>PF-EMI {@code JemiRecipeSlot.getTooltip()} returns {@code List.of()}; the fallback helper
 *       ensures any JEMI-backed slot still supplies full item tooltip lines.</li>
 * </ol>
 * Pure ASM in the early layer; loads zero game, LDLib2, EMI, or JEI classes directly.
 */
public final class EmbersRecipeTooltipFixProvider implements ClassProcessorProvider, Opcodes {
    public static final String TARGET = "dev/emi/emi/jemi/impl/JemiRecipeSlot";
    public static final String LDLIB_WIDGET = "com/lowdragmc/lowdraglib2/gui/ui/ModularUIWidget";
    public static final String LDLIB_ELEMENT = "com/lowdragmc/lowdraglib2/gui/ui/UIElement";
    public static final String LDLIB_MODULAR_UI = "com/lowdragmc/lowdraglib2/gui/ui/ModularUI";
    public static final String LDLIB_EVENT = "com/lowdragmc/lowdraglib2/gui/ui/event/UIEvent";
    public static final String LDLIB_DISPATCHER = "com/lowdragmc/lowdraglib2/gui/ui/event/UIEventDispatcher";

    public static final String METHOD_NAME = "getTooltip";
    public static final String METHOD_DESC = "()Ljava/util/List;";
    public static final String HELPER_NAME = "reforging$jemiSlotTooltip";
    public static final String HELPER_DESC = "(Ljava/lang/Object;)Ljava/util/List;";
    public static final String TEMPLATE_OWNER = "net/latrox/reforging/clientedge/EmbersRecipeTooltipFixTemplate";
    public static final String TEMPLATE_RESOURCE = "/" + TEMPLATE_OWNER + ".class";

    @Override
    public void createProcessors(Context context, Collector collector) {
        collector.add(new Processor());
    }

    public static final class Processor implements ClassProcessor {
        @Override
        public ProcessorName name() {
            return new ProcessorName("reforging", "embers_recipe_tooltip_fix");
        }

        @Override
        public Set<ProcessorName> runsBefore() {
            return Set.of(ClassProcessorIds.MIXIN);
        }

        @Override
        public boolean handlesClass(SelectionContext context) {
            if (context.empty()) {
                return false;
            }
            String internal = context.type().getInternalName();
            return TARGET.equals(internal)
                    || LDLIB_WIDGET.equals(internal)
                    || LDLIB_ELEMENT.equals(internal);
        }

        @Override
        public ComputeFlags processClass(TransformationContext context) {
            String name = context.node().name;
            if (LDLIB_WIDGET.equals(name)) {
                boolean changed = rewriteModularUIWidget(context.node());
                context.audit(changed
                        ? "Populate UIEvent.x/y on LDLib2 ModularUIWidget hoverTooltips dispatch for quest recipe hover"
                        : "LDLib2 ModularUIWidget hoverTooltips coordinates already populated");
                return changed ? ComputeFlags.COMPUTE_FRAMES : ComputeFlags.SIMPLE_REWRITE;
            }
            if (LDLIB_ELEMENT.equals(name)) {
                boolean changed = rewriteUIElement(context.node());
                context.audit(changed
                        ? "Populate UIEvent.x/y on LDLib2 UIElement.collectHoverTooltips for quest recipe hover"
                        : "LDLib2 UIElement.collectHoverTooltips coordinates already populated");
                return changed ? ComputeFlags.COMPUTE_FRAMES : ComputeFlags.SIMPLE_REWRITE;
            }
            boolean changed = rewrite(context.node());
            context.audit(changed
                    ? "Restore item hover tooltips for JemiRecipeSlot.getTooltip() in quest recipe widgets"
                    : "JemiRecipeSlot.getTooltip() tooltip fallback already present");
            return changed ? ComputeFlags.COMPUTE_FRAMES : ComputeFlags.SIMPLE_REWRITE;
        }
    }

    /**
     * Patches {@code ModularUIWidget.extractRenderState(GuiGraphicsExtractor, int mouseX, int mouseY, float)}
     * so the {@code hoverTooltips} {@code UIEvent} carries the real {@code mouseX} / {@code mouseY}.
     */
    public static boolean rewriteModularUIWidget(ClassNode node) {
        require(LDLIB_WIDGET.equals(node.name), "unexpected widget class: " + node.name);
        List<MethodNode> methods = node.methods.stream()
                .filter(m -> m.name.equals("extractRenderState")
                        && m.desc.equals("(Lnet/minecraft/client/gui/GuiGraphicsExtractor;IIF)V"))
                .toList();
        require(methods.size() == 1, "missing or ambiguous ModularUIWidget.extractRenderState");
        MethodNode m = methods.get(0);

        // Locate the hoverTooltips dispatch: LDC "hoverTooltips" -> UIEvent.create -> ... -> dispatchDirectEvent(e, false)
        int eventVar = -1;
        MethodInsnNode dispatchAnchor = null;
        boolean sawHoverLiteral = false;
        boolean alreadySetsX = false;

        for (AbstractInsnNode insn : m.instructions) {
            if (insn instanceof LdcInsnNode ldc && "hoverTooltips".equals(ldc.cst)) {
                sawHoverLiteral = true;
                eventVar = -1;
                alreadySetsX = false;
                continue;
            }
            if (!sawHoverLiteral) {
                continue;
            }
            if (eventVar < 0 && insn instanceof VarInsnNode vi && vi.getOpcode() == ASTORE) {
                eventVar = vi.var;
                continue;
            }
            if (insn instanceof FieldInsnNode fi
                    && fi.getOpcode() == PUTFIELD
                    && LDLIB_EVENT.equals(fi.owner)
                    && "x".equals(fi.name)
                    && "F".equals(fi.desc)) {
                alreadySetsX = true;
            }
            if (insn instanceof MethodInsnNode mi
                    && mi.getOpcode() == INVOKESTATIC
                    && LDLIB_DISPATCHER.equals(mi.owner)
                    && "dispatchDirectEvent".equals(mi.name)
                    && "(Lcom/lowdragmc/lowdraglib2/gui/ui/event/UIEvent;Z)V".equals(mi.desc)) {
                dispatchAnchor = mi;
                break;
            }
        }

        require(sawHoverLiteral && eventVar >= 0 && dispatchAnchor != null,
                "could not locate ModularUIWidget hoverTooltips dispatch anchor");
        if (alreadySetsX) {
            return false;
        }

        // Walk back past the `aload eventVar; iconst_0` arguments of dispatchDirectEvent(e, false)
        AbstractInsnNode insertBefore = dispatchAnchor;
        AbstractInsnNode prev1 = previousReal(dispatchAnchor);
        AbstractInsnNode prev2 = prev1 != null ? previousReal(prev1) : null;
        if (prev1 != null && prev1.getOpcode() == ICONST_0
                && prev2 instanceof VarInsnNode vi && vi.getOpcode() == ALOAD && vi.var == eventVar) {
            insertBefore = prev2;
        } else {
            require(false, "unexpected argument sequence before ModularUIWidget dispatchDirectEvent");
        }

        InsnList patch = new InsnList();
        patch.add(new VarInsnNode(ALOAD, eventVar));
        patch.add(new VarInsnNode(ILOAD, 2));
        patch.add(new InsnNode(I2F));
        patch.add(new FieldInsnNode(PUTFIELD, LDLIB_EVENT, "x", "F"));
        patch.add(new VarInsnNode(ALOAD, eventVar));
        patch.add(new VarInsnNode(ILOAD, 3));
        patch.add(new InsnNode(I2F));
        patch.add(new FieldInsnNode(PUTFIELD, LDLIB_EVENT, "y", "F"));
        m.instructions.insertBefore(insertBefore, patch);
        return true;
    }

    /**
     * Patches {@code UIElement.collectHoverTooltips()} so direct callers also receive the active
     * {@code ModularUI.getLastMouseX/Y()} coordinates on the {@code hoverTooltips} {@code UIEvent}.
     */
    public static boolean rewriteUIElement(ClassNode node) {
        require(LDLIB_ELEMENT.equals(node.name), "unexpected element class: " + node.name);
        List<MethodNode> methods = node.methods.stream()
                .filter(m -> m.name.equals("collectHoverTooltips")
                        && m.desc.equals("()Lcom/lowdragmc/lowdraglib2/gui/ui/event/HoverTooltips;"))
                .toList();
        require(methods.size() == 1, "missing or ambiguous UIElement.collectHoverTooltips");
        MethodNode m = methods.get(0);

        int eventVar = -1;
        MethodInsnNode dispatchAnchor = null;
        boolean sawHoverLiteral = false;
        boolean alreadySetsX = false;

        for (AbstractInsnNode insn : m.instructions) {
            if (insn instanceof LdcInsnNode ldc && "hoverTooltips".equals(ldc.cst)) {
                sawHoverLiteral = true;
                continue;
            }
            if (!sawHoverLiteral) {
                continue;
            }
            if (eventVar < 0 && insn instanceof VarInsnNode vi && vi.getOpcode() == ASTORE) {
                eventVar = vi.var;
                continue;
            }
            if (insn instanceof FieldInsnNode fi
                    && fi.getOpcode() == PUTFIELD
                    && LDLIB_EVENT.equals(fi.owner)
                    && "x".equals(fi.name)
                    && "F".equals(fi.desc)) {
                alreadySetsX = true;
            }
            if (insn instanceof MethodInsnNode mi
                    && mi.getOpcode() == INVOKESTATIC
                    && LDLIB_DISPATCHER.equals(mi.owner)
                    && "dispatchDirectEvent".equals(mi.name)
                    && "(Lcom/lowdragmc/lowdraglib2/gui/ui/event/UIEvent;Z)V".equals(mi.desc)) {
                dispatchAnchor = mi;
                break;
            }
        }

        require(sawHoverLiteral && eventVar >= 0 && dispatchAnchor != null,
                "could not locate UIElement.collectHoverTooltips dispatch anchor");
        if (alreadySetsX) {
            return false;
        }

        AbstractInsnNode prev1 = previousReal(dispatchAnchor);
        AbstractInsnNode prev2 = prev1 != null ? previousReal(prev1) : null;
        require(prev1 != null && prev1.getOpcode() == ICONST_0
                && prev2 instanceof VarInsnNode vi && vi.getOpcode() == ALOAD && vi.var == eventVar,
                "unexpected argument sequence before UIElement dispatchDirectEvent");

        int muiVar = m.maxLocals;
        LabelNode skipLabel = new LabelNode();
        InsnList patch = new InsnList();
        patch.add(new VarInsnNode(ALOAD, 0));
        patch.add(new MethodInsnNode(INVOKEVIRTUAL, LDLIB_ELEMENT, "getModularUI",
                "()L" + LDLIB_MODULAR_UI + ";", false));
        patch.add(new VarInsnNode(ASTORE, muiVar));
        patch.add(new VarInsnNode(ALOAD, muiVar));
        patch.add(new JumpInsnNode(IFNULL, skipLabel));
        patch.add(new VarInsnNode(ALOAD, eventVar));
        patch.add(new VarInsnNode(ALOAD, muiVar));
        patch.add(new MethodInsnNode(INVOKEVIRTUAL, LDLIB_MODULAR_UI, "getLastMouseX", "()F", false));
        patch.add(new FieldInsnNode(PUTFIELD, LDLIB_EVENT, "x", "F"));
        patch.add(new VarInsnNode(ALOAD, eventVar));
        patch.add(new VarInsnNode(ALOAD, muiVar));
        patch.add(new MethodInsnNode(INVOKEVIRTUAL, LDLIB_MODULAR_UI, "getLastMouseY", "()F", false));
        patch.add(new FieldInsnNode(PUTFIELD, LDLIB_EVENT, "y", "F"));
        patch.add(skipLabel);

        m.instructions.insertBefore(prev2, patch);
        m.maxLocals = Math.max(m.maxLocals, muiVar + 1);
        return true;
    }

    public static boolean rewrite(ClassNode node) {
        require(TARGET.equals(node.name), "unexpected class: " + node.name);
        List<MethodNode> methods = node.methods.stream()
                .filter(m -> m.name.equals(METHOD_NAME) && m.desc.equals(METHOD_DESC))
                .toList();
        require(methods.size() == 1, "missing or ambiguous JemiRecipeSlot.getTooltip()Ljava/util/List;");
        MethodNode m = methods.get(0);
        require((m.access & ACC_STATIC) == 0 && (m.access & (ACC_ABSTRACT | ACC_NATIVE)) == 0,
                "changed getTooltip method kind");

        boolean hasHelper = node.methods.stream()
                .anyMatch(x -> x.name.equals(HELPER_NAME) && x.desc.equals(HELPER_DESC));
        boolean callsHelper = false;
        for (AbstractInsnNode insn : m.instructions) {
            if (insn instanceof MethodInsnNode mi
                    && mi.getOpcode() == INVOKESTATIC
                    && TARGET.equals(mi.owner)
                    && HELPER_NAME.equals(mi.name)
                    && HELPER_DESC.equals(mi.desc)) {
                callsHelper = true;
            }
        }
        if (hasHelper && callsHelper) {
            return false;
        }
        require(!hasHelper && !callsHelper, "partially applied JemiRecipeSlot tooltip fix");

        MethodNode helper;
        try (InputStream in = EmbersRecipeTooltipFixProvider.class.getResourceAsStream(TEMPLATE_RESOURCE)) {
            require(in != null, "missing EmbersRecipeTooltipFixTemplate bytecode resource");
            ClassNode template = new ClassNode();
            new ClassReader(in).accept(template, 0);
            helper = template.methods.stream()
                    .filter(x -> x.name.equals("buildTooltip") && x.desc.equals(HELPER_DESC))
                    .findFirst()
                    .orElseThrow(() -> new IllegalStateException(
                            "ReForging recipe tooltip fix: template method missing"));
        } catch (IOException e) {
            throw new IllegalStateException("ReForging recipe tooltip fix: template load failed", e);
        }

        for (AbstractInsnNode insn : helper.instructions) {
            require(!(insn instanceof InvokeDynamicInsnNode),
                    "unexpected invokedynamic in recipe tooltip template");
            if (insn instanceof FieldInsnNode f) {
                require(!TEMPLATE_OWNER.equals(f.owner), "unexpected field in recipe tooltip template");
            } else if (insn instanceof MethodInsnNode mi) {
                require(!TEMPLATE_OWNER.equals(mi.owner), "unexpected self call in recipe tooltip template");
            } else if (insn instanceof LdcInsnNode l && l.cst instanceof Type t) {
                require(!TEMPLATE_OWNER.equals(t.getInternalName()),
                        "unexpected self class literal in recipe tooltip template");
            }
        }

        helper.name = HELPER_NAME;
        helper.access = ACC_PRIVATE | ACC_STATIC | ACC_SYNTHETIC;
        node.methods.add(helper);

        m.instructions.clear();
        if (m.tryCatchBlocks != null) {
            m.tryCatchBlocks.clear();
        }
        if (m.localVariables != null) {
            m.localVariables.clear();
        }
        m.instructions.add(new VarInsnNode(ALOAD, 0));
        m.instructions.add(new MethodInsnNode(INVOKESTATIC, TARGET, HELPER_NAME, HELPER_DESC, false));
        m.instructions.add(new InsnNode(ARETURN));
        m.maxStack = 1;
        m.maxLocals = 1;
        return true;
    }

    private static AbstractInsnNode previousReal(AbstractInsnNode insn) {
        AbstractInsnNode cur = insn.getPrevious();
        while (cur != null && cur.getOpcode() < 0) {
            cur = cur.getPrevious();
        }
        return cur;
    }

    private static void require(boolean condition, String detail) {
        if (!condition) {
            throw new IllegalStateException("ReForging recipe tooltip fix: " + detail);
        }
    }
}
