package net.latrox.reforging.clientedge;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Set;
import net.neoforged.neoforgespi.transformation.*;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;

/**
 * Enhances {@code de.artemis.omniwheel.client.overlay.OmniWheelOverlay} so hovering any slice
 * (in both root and submenus, where the center panel holds the Back button) displays a sleek
 * ReForging glass info pill directly beneath the wheel ring with the source mod name and full
 * uncut action description.
 *
 * <p>Uses only ASM in the early module; loads zero game or mod classes directly. The rendering
 * body is read as compiled bytecode from {@code OmniWheelHoverPillTemplate.class} and injected
 * into {@code OmniWheelOverlay} alongside a small ASM bridge method.
 */
public final class OmniWheelHoverPillProvider implements ClassProcessorProvider, Opcodes {
    public static final String TARGET = "de/artemis/omniwheel/client/overlay/OmniWheelOverlay";
    public static final String VISUAL = "de/artemis/omniwheel/client/overlay/OmniWheelOverlay$WheelVisual";
    public static final String ENTRY = "de/artemis/omniwheel/common/wheel/WheelEntry";
    public static final String ACTION = "de/artemis/omniwheel/common/action/WheelAction";
    public static final String GFX = "net/minecraft/client/gui/GuiGraphicsExtractor";
    public static final String MC = "net/minecraft/client/Minecraft";
    public static final String RENDER_NAME = "render";
    public static final String RENDER_DESC = "(L" + GFX + ";)V";
    public static final String CENTER_NAME = "drawCenterPanel";
    public static final String CENTER_DESC = "(L" + GFX + ";L" + MC + ";IIL" + VISUAL + ";)V";
    public static final String BRIDGE_NAME = "reforging$drawHoverPillBridge";
    public static final String BRIDGE_DESC = CENTER_DESC;
    public static final String PILL_NAME = "reforging$renderHoverPill";
    public static final String PILL_DESC = "(L" + GFX + ";L" + MC + ";IILjava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/Object;)V";
    public static final String TEMPLATE_RESOURCE = "/net/latrox/reforging/clientedge/OmniWheelHoverPillTemplate.class";

    @Override
    public void createProcessors(Context context, Collector collector) {
        collector.add(new Processor());
    }

    public static final class Processor implements ClassProcessor {
        @Override
        public ProcessorName name() {
            return new ProcessorName("reforging", "omniwheel_hover_pill");
        }

        @Override
        public Set<ProcessorName> runsBefore() {
            return Set.of(ClassProcessorIds.MIXIN);
        }

        @Override
        public boolean handlesClass(SelectionContext context) {
            return !context.empty() && TARGET.equals(context.type().getInternalName());
        }

        @Override
        public ComputeFlags processClass(TransformationContext context) {
            boolean changed = rewrite(context.node());
            context.audit(changed
                    ? "Inject OmniWheel hover info pill (Mod Name | Full Description) beneath radial wheel"
                    : "OmniWheel hover info pill already present");
            return changed ? ComputeFlags.COMPUTE_FRAMES : ComputeFlags.SIMPLE_REWRITE;
        }
    }

    public static boolean rewrite(ClassNode node) {
        require(TARGET.equals(node.name), "unexpected class");
        List<MethodNode> renders = node.methods.stream()
                .filter(m -> m.name.equals(RENDER_NAME) && m.desc.equals(RENDER_DESC))
                .toList();
        require(renders.size() == 1, "missing or ambiguous OmniWheelOverlay.render");
        MethodNode render = renders.get(0);
        require((render.access & (ACC_STATIC | ACC_ABSTRACT | ACC_NATIVE)) == 0, "changed render method kind");

        boolean hasBridge = node.methods.stream().anyMatch(m -> m.name.equals(BRIDGE_NAME) && m.desc.equals(BRIDGE_DESC));
        boolean hasPill = node.methods.stream().anyMatch(m -> m.name.equals(PILL_NAME) && m.desc.equals(PILL_DESC));

        MethodInsnNode centerCall = null;
        int centerCalls = 0;
        int bridgeCalls = 0;
        for (AbstractInsnNode insn : render.instructions) {
            if (insn instanceof MethodInsnNode m) {
                if (m.getOpcode() == INVOKEVIRTUAL && !m.itf
                        && m.owner.equals(TARGET) && m.name.equals(CENTER_NAME) && m.desc.equals(CENTER_DESC)) {
                    centerCall = m;
                    centerCalls++;
                } else if (m.getOpcode() == INVOKESTATIC && !m.itf
                        && m.owner.equals(TARGET) && m.name.equals(BRIDGE_NAME) && m.desc.equals(BRIDGE_DESC)) {
                    bridgeCalls++;
                }
            }
        }
        require(centerCalls == 1 && centerCall != null, "missing or ambiguous drawCenterPanel call in render");
        if (hasBridge && hasPill && bridgeCalls == 1) {
            return false;
        }
        require(!hasBridge && !hasPill && bridgeCalls == 0, "partially applied OmniWheel hover pill");

        // Verify the exact argument locals feeding drawCenterPanel(graphics, mc, uiWidth, uiHeight, visual)
        AbstractInsnNode a5 = prevCode(centerCall);
        AbstractInsnNode a4 = prevCode(a5);
        AbstractInsnNode a3 = prevCode(a4);
        AbstractInsnNode a2 = prevCode(a3);
        AbstractInsnNode a1 = prevCode(a2);
        AbstractInsnNode a0 = prevCode(a1);
        require(var(a0, ALOAD, 0)
                && var(a1, ALOAD, 1)
                && var(a2, ALOAD, 2)
                && var(a3, ILOAD, 7)
                && var(a4, ILOAD, 8)
                && var(a5, ALOAD, 9),
                "unexpected local slots before drawCenterPanel");

        // Load template method bytes without loading any game/mod classes in the early module
        MethodNode pillMethod;
        try (InputStream in = OmniWheelHoverPillProvider.class.getResourceAsStream(TEMPLATE_RESOURCE)) {
            require(in != null, "missing OmniWheelHoverPillTemplate bytecode resource");
            ClassNode template = new ClassNode();
            new ClassReader(in).accept(template, 0);
            pillMethod = template.methods.stream()
                    .filter(m -> m.name.equals("renderHoverPill") && m.desc.equals(PILL_DESC))
                    .findFirst()
                    .orElseThrow(() -> new IllegalStateException("ReForging OmniWheel hover pill: template method missing"));
        } catch (IOException e) {
            throw new IllegalStateException("ReForging OmniWheel hover pill: template load failed", e);
        }

        // Verify zero invokedynamic or self-owner calls inside template method
        for (AbstractInsnNode insn : pillMethod.instructions) {
            require(!(insn instanceof InvokeDynamicInsnNode), "unexpected invokedynamic in hover pill template");
            if (insn instanceof MethodInsnNode m) {
                require(!m.owner.equals("net/latrox/reforging/clientedge/OmniWheelHoverPillTemplate"),
                        "unexpected self call in hover pill template: " + m.name);
            }
        }
        pillMethod.name = PILL_NAME;
        pillMethod.access = ACC_PRIVATE | ACC_STATIC | ACC_SYNTHETIC;
        node.methods.add(pillMethod);

        // Generate clean ASM bridge inside OmniWheelOverlay (legal JVM access to package-private WheelVisual)
        MethodNode bridge = buildBridgeMethod();
        node.methods.add(bridge);

        // Call bridge immediately after drawCenterPanel (inside scaled wheel matrix, before pose().popMatrix())
        InsnList call = new InsnList();
        call.add(new VarInsnNode(ALOAD, 1));
        call.add(new VarInsnNode(ALOAD, 2));
        call.add(new VarInsnNode(ILOAD, 7));
        call.add(new VarInsnNode(ILOAD, 8));
        call.add(new VarInsnNode(ALOAD, 9));
        call.add(new MethodInsnNode(INVOKESTATIC, TARGET, BRIDGE_NAME, BRIDGE_DESC, false));
        render.instructions.insert(centerCall, call);
        render.maxStack = Math.max(render.maxStack, 6);
        return true;
    }

    private static MethodNode buildBridgeMethod() {
        MethodNode m = new MethodNode(ACC_PRIVATE | ACC_STATIC | ACC_SYNTHETIC, BRIDGE_NAME, BRIDGE_DESC, null, null);
        // Params: 0=graphics, 1=mc, 2=uiWidth, 3=uiHeight, 4=visual
        // Locals: 5=hoveredIndex (int), 6=entries (List), 7=entry (WheelEntry)
        LabelNode done = new LabelNode();
        InsnList ins = m.instructions;
        ins.add(new VarInsnNode(ALOAD, 4));
        ins.add(new JumpInsnNode(IFNULL, done));
        ins.add(new VarInsnNode(ALOAD, 4));
        ins.add(new MethodInsnNode(INVOKEVIRTUAL, VISUAL, "centerBackHovered", "()Z", false));
        ins.add(new JumpInsnNode(IFNE, done));
        ins.add(new VarInsnNode(ALOAD, 4));
        ins.add(new MethodInsnNode(INVOKEVIRTUAL, VISUAL, "hoveredIndex", "()I", false));
        ins.add(new VarInsnNode(ISTORE, 5));
        ins.add(new VarInsnNode(ILOAD, 5));
        ins.add(new JumpInsnNode(IFLT, done));
        ins.add(new VarInsnNode(ALOAD, 4));
        ins.add(new MethodInsnNode(INVOKEVIRTUAL, VISUAL, "entries", "()Ljava/util/List;", false));
        ins.add(new VarInsnNode(ASTORE, 6));
        ins.add(new VarInsnNode(ALOAD, 6));
        ins.add(new JumpInsnNode(IFNULL, done));
        ins.add(new VarInsnNode(ILOAD, 5));
        ins.add(new VarInsnNode(ALOAD, 6));
        ins.add(new MethodInsnNode(INVOKEINTERFACE, "java/util/List", "size", "()I", true));
        ins.add(new JumpInsnNode(IF_ICMPGE, done));
        ins.add(new VarInsnNode(ALOAD, 6));
        ins.add(new VarInsnNode(ILOAD, 5));
        ins.add(new MethodInsnNode(INVOKEINTERFACE, "java/util/List", "get", "(I)Ljava/lang/Object;", true));
        ins.add(new TypeInsnNode(CHECKCAST, ENTRY));
        ins.add(new VarInsnNode(ASTORE, 7));
        ins.add(new VarInsnNode(ALOAD, 7));
        ins.add(new JumpInsnNode(IFNULL, done));

        // Invoke reforging$renderHoverPill(graphics, mc, uiWidth, uiHeight, label, description, glyph, action)
        ins.add(new VarInsnNode(ALOAD, 0));
        ins.add(new VarInsnNode(ALOAD, 1));
        ins.add(new VarInsnNode(ILOAD, 2));
        ins.add(new VarInsnNode(ILOAD, 3));
        ins.add(new VarInsnNode(ALOAD, 7));
        ins.add(new MethodInsnNode(INVOKEVIRTUAL, ENTRY, "label", "()Ljava/lang/String;", false));
        ins.add(new VarInsnNode(ALOAD, 7));
        ins.add(new MethodInsnNode(INVOKEVIRTUAL, ENTRY, "description", "()Ljava/lang/String;", false));
        ins.add(new VarInsnNode(ALOAD, 7));
        ins.add(new MethodInsnNode(INVOKEVIRTUAL, ENTRY, "glyph", "()Ljava/lang/String;", false));
        ins.add(new VarInsnNode(ALOAD, 7));
        ins.add(new MethodInsnNode(INVOKEVIRTUAL, ENTRY, "action", "()L" + ACTION + ";", false));
        ins.add(new MethodInsnNode(INVOKESTATIC, TARGET, PILL_NAME, PILL_DESC, false));

        ins.add(done);
        ins.add(new InsnNode(RETURN));
        m.maxStack = 9;
        m.maxLocals = 8;
        return m;
    }

    private static AbstractInsnNode prevCode(AbstractInsnNode node) {
        if (node == null) return null;
        AbstractInsnNode cur = node.getPrevious();
        while (cur != null && cur.getOpcode() < 0) cur = cur.getPrevious();
        return cur;
    }

    private static boolean var(AbstractInsnNode node, int opcode, int local) {
        return node instanceof VarInsnNode v && v.getOpcode() == opcode && v.var == local;
    }

    private static void require(boolean condition, String detail) {
        if (!condition) {
            throw new IllegalStateException("ReForging OmniWheel hover pill: " + detail);
        }
    }
}
