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
 * Anchors right-aligned Immersive Overlays badges ({@code cc.cassian.immersiveoverlays.overlay.OverlayHelpers})
 * cleanly to the left of Xaero's Minimap whenever Xaero's Minimap is active in the top-right corner.
 *
 * <p>Keeps the top-left corner free for user HUD elements (such as Sodium Extra FPS), preserves
 * Xaero's Minimap and Coordinates in the top-right corner, and keeps the space directly beneath
 * Coordinates free for Stylish Effects. If Xaero's Minimap is hidden, absent, centered, or moved
 * away from the top-right corner, placement transparently falls back to Immersive Overlays'
 * original right-edge anchor. Left-aligned overlays ({@code isLeft == true}) are never modified.
 *
 * <p>Uses only ASM in the early module; loads zero game or mod classes directly. The runtime
 * adjustment method is read as compiled bytecode from {@code ImmersiveOverlaysMinimapAnchorTemplate.class}
 * and injected into {@code OverlayHelpers}.
 */
public final class ImmersiveOverlaysMinimapAnchorProvider implements ClassProcessorProvider, Opcodes {
    public static final String TARGET = "cc/cassian/immersiveoverlays/overlay/OverlayHelpers";
    public static final String GET_PLACEMENT_NAME = "getPlacement";
    public static final String GET_PLACEMENT_DESC = "(IIZ)I";
    public static final String ADJUST_NAME = "reforging$adjustPlacementForXaeroMinimap";
    public static final String ADJUST_DESC = "(IIIZ)I";
    public static final String CACHE_FIELD_NAME = "reforging$xaeroMinimapAnchorCache";
    public static final String CACHE_FIELD_DESC = "[Ljava/lang/Object;";
    public static final String TEMPLATE_OWNER = "net/latrox/reforging/clientedge/ImmersiveOverlaysMinimapAnchorTemplate";
    public static final String TEMPLATE_RESOURCE = "/" + TEMPLATE_OWNER + ".class";

    @Override
    public void createProcessors(Context context, Collector collector) {
        collector.add(new Processor());
    }

    public static final class Processor implements ClassProcessor {
        @Override
        public ProcessorName name() {
            return new ProcessorName("reforging", "immersiveoverlays_minimap_anchor");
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
                    ? "Anchor right-aligned Immersive Overlays badges directly left of top-right Xaero's Minimap"
                    : "Immersive Overlays Xaero minimap anchor already present");
            return changed ? ComputeFlags.COMPUTE_FRAMES : ComputeFlags.SIMPLE_REWRITE;
        }
    }

    public static boolean rewrite(ClassNode node) {
        require(TARGET.equals(node.name), "unexpected class: " + node.name);
        List<MethodNode> methods = node.methods.stream()
                .filter(m -> m.name.equals(GET_PLACEMENT_NAME) && m.desc.equals(GET_PLACEMENT_DESC))
                .toList();
        require(methods.size() == 1, "missing or ambiguous OverlayHelpers.getPlacement(IIZ)I");
        MethodNode getPlacement = methods.get(0);
        require((getPlacement.access & ACC_STATIC) != 0
                && (getPlacement.access & (ACC_ABSTRACT | ACC_NATIVE)) == 0,
                "changed getPlacement method kind");

        boolean hasAdjust = node.methods.stream()
                .anyMatch(m -> m.name.equals(ADJUST_NAME) && m.desc.equals(ADJUST_DESC));
        boolean hasCacheField = node.fields.stream()
                .anyMatch(f -> f.name.equals(CACHE_FIELD_NAME) && f.desc.equals(CACHE_FIELD_DESC));
        int adjustCalls = 0;
        int returns = 0;
        for (AbstractInsnNode insn : getPlacement.instructions) {
            if (insn.getOpcode() == IRETURN) {
                returns++;
            } else if (insn instanceof MethodInsnNode m
                    && m.getOpcode() == INVOKESTATIC
                    && !m.itf
                    && TARGET.equals(m.owner)
                    && ADJUST_NAME.equals(m.name)
                    && ADJUST_DESC.equals(m.desc)) {
                adjustCalls++;
            }
        }
        require(returns > 0, "no IRETURN in getPlacement");
        if (hasAdjust && hasCacheField && adjustCalls == returns) {
            return false;
        }
        require(!hasAdjust && !hasCacheField && adjustCalls == 0,
                "partially applied Immersive Overlays minimap anchor");

        MethodNode adjustMethod;
        try (InputStream in = ImmersiveOverlaysMinimapAnchorProvider.class.getResourceAsStream(TEMPLATE_RESOURCE)) {
            require(in != null, "missing ImmersiveOverlaysMinimapAnchorTemplate bytecode resource");
            ClassNode template = new ClassNode();
            new ClassReader(in).accept(template, 0);
            adjustMethod = template.methods.stream()
                    .filter(m -> m.name.equals("adjustPlacement") && m.desc.equals(ADJUST_DESC))
                    .findFirst()
                    .orElseThrow(() -> new IllegalStateException(
                            "ReForging Immersive Overlays minimap anchor: template method missing"));
        } catch (IOException e) {
            throw new IllegalStateException(
                    "ReForging Immersive Overlays minimap anchor: template load failed", e);
        }

        // Rewrite template cache field owner to OverlayHelpers and reject any invokedynamic or self-method call
        for (AbstractInsnNode insn : adjustMethod.instructions) {
            require(!(insn instanceof InvokeDynamicInsnNode),
                    "unexpected invokedynamic in minimap anchor template");
            if (insn instanceof FieldInsnNode f && TEMPLATE_OWNER.equals(f.owner)) {
                require("xaeroCache".equals(f.name) && CACHE_FIELD_DESC.equals(f.desc),
                        "unexpected template field reference: " + f.name + f.desc);
                f.owner = TARGET;
                f.name = CACHE_FIELD_NAME;
            } else if (insn instanceof MethodInsnNode m) {
                require(!TEMPLATE_OWNER.equals(m.owner),
                        "unexpected self call in minimap anchor template: " + m.name);
            } else if (insn instanceof LdcInsnNode l && l.cst instanceof Type t) {
                require(!TEMPLATE_OWNER.equals(t.getInternalName()),
                        "unexpected self class literal in minimap anchor template");
            }
        }

        node.fields.add(new FieldNode(
                ACC_PRIVATE | ACC_STATIC | ACC_VOLATILE | ACC_SYNTHETIC,
                CACHE_FIELD_NAME,
                CACHE_FIELD_DESC,
                null,
                null));

        adjustMethod.name = ADJUST_NAME;
        adjustMethod.access = ACC_PRIVATE | ACC_STATIC | ACC_SYNTHETIC;
        node.methods.add(adjustMethod);

        // Wrap every IRETURN in getPlacement(screenWidth, width, isLeft) with adjustPlacement(defaultX, screenWidth, width, isLeft)
        List<AbstractInsnNode> returnNodes = new java.util.ArrayList<>();
        for (AbstractInsnNode insn : getPlacement.instructions) {
            if (insn.getOpcode() == IRETURN) {
                returnNodes.add(insn);
            }
        }
        for (AbstractInsnNode ret : returnNodes) {
            InsnList hook = new InsnList();
            hook.add(new VarInsnNode(ILOAD, 0));
            hook.add(new VarInsnNode(ILOAD, 1));
            hook.add(new VarInsnNode(ILOAD, 2));
            hook.add(new MethodInsnNode(INVOKESTATIC, TARGET, ADJUST_NAME, ADJUST_DESC, false));
            getPlacement.instructions.insertBefore(ret, hook);
        }
        getPlacement.maxStack = Math.max(getPlacement.maxStack, 4);
        return true;
    }

    private static void require(boolean condition, String detail) {
        if (!condition) {
            throw new IllegalStateException("ReForging Immersive Overlays minimap anchor: " + detail);
        }
    }
}
