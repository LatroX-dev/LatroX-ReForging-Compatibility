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
 * Sorts PF-EMI's {@code index-source: registered} item list cleanly by Mod:
 * Minecraft first, followed by all other mods alphabetically A-Z by display mod name.
 *
 * <p>Patches {@code dev.emi.emi.registry.EmiStackList.reload()} where the namespace-grouped
 * {@code Map<String, IndexGroup>} values are appended into the group list. Leaves creative-tab
 * ordering completely untouched when the player selects {@code creative} mode.
 * Pure ASM in the early layer; loads zero game or EMI classes directly.
 */
public final class EmiModSortProvider implements ClassProcessorProvider, Opcodes {
    public static final String TARGET = "dev/emi/emi/registry/EmiStackList";
    public static final String METHOD_NAME = "reload";
    public static final String METHOD_DESC = "()V";
    public static final String HELPER_NAME = "reforging$orderNamespaceGroups";
    public static final String HELPER_DESC = "(Ljava/util/Map;)Ljava/util/Collection;";
    public static final String TEMPLATE_OWNER = "net/latrox/reforging/clientedge/EmiModSortTemplate";
    public static final String TEMPLATE_RESOURCE = "/" + TEMPLATE_OWNER + ".class";

    @Override
    public void createProcessors(Context context, Collector collector) {
        collector.add(new Processor());
    }

    public static final class Processor implements ClassProcessor {
        @Override
        public ProcessorName name() {
            return new ProcessorName("reforging", "emi_mod_sort");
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
                    ? "Order EMI registered index groups with Minecraft first, then mods A-Z"
                    : "EMI registered index alphabetical mod sort already present");
            return changed ? ComputeFlags.COMPUTE_FRAMES : ComputeFlags.SIMPLE_REWRITE;
        }
    }

    public static boolean rewrite(ClassNode node) {
        require(TARGET.equals(node.name), "unexpected class: " + node.name);
        List<MethodNode> methods = node.methods.stream()
                .filter(m -> m.name.equals(METHOD_NAME) && m.desc.equals(METHOD_DESC))
                .toList();
        require(methods.size() == 1, "missing or ambiguous EmiStackList.reload()V");
        MethodNode m = methods.get(0);

        boolean hasHelper = node.methods.stream()
                .anyMatch(x -> x.name.equals(HELPER_NAME) && x.desc.equals(HELPER_DESC));
        boolean callsHelper = false;
        MethodInsnNode valuesAnchor = null;

        for (AbstractInsnNode insn : m.instructions) {
            if (insn instanceof MethodInsnNode mi) {
                if (mi.getOpcode() == INVOKESTATIC
                        && TARGET.equals(mi.owner)
                        && HELPER_NAME.equals(mi.name)
                        && HELPER_DESC.equals(mi.desc)) {
                    callsHelper = true;
                }
                if (mi.getOpcode() == INVOKEINTERFACE
                        && "java/util/Map".equals(mi.owner)
                        && "values".equals(mi.name)
                        && "()Ljava/util/Collection;".equals(mi.desc)) {
                    AbstractInsnNode next = nextReal(mi);
                    if (next instanceof MethodInsnNode mi2
                            && mi2.getOpcode() == INVOKEINTERFACE
                            && "java/util/List".equals(mi2.owner)
                            && "addAll".equals(mi2.name)
                            && "(Ljava/util/Collection;)Z".equals(mi2.desc)) {
                        require(valuesAnchor == null, "ambiguous Map.values() -> List.addAll anchor in EmiStackList.reload");
                        valuesAnchor = mi;
                    }
                }
            }
        }

        if (hasHelper && callsHelper) {
            return false;
        }
        require(!hasHelper && !callsHelper, "partially applied EmiModSort rewrite");
        require(valuesAnchor != null, "missing Map.values() -> List.addAll anchor in EmiStackList.reload");

        MethodNode helper = loadTemplateHelper();
        helper.name = HELPER_NAME;
        helper.access = ACC_PRIVATE | ACC_STATIC | ACC_SYNTHETIC;
        node.methods.add(helper);

        m.instructions.set(
                valuesAnchor,
                new MethodInsnNode(INVOKESTATIC, TARGET, HELPER_NAME, HELPER_DESC, false)
        );
        return true;
    }

    private static MethodNode loadTemplateHelper() {
        try (InputStream in = EmiModSortProvider.class.getResourceAsStream(TEMPLATE_RESOURCE)) {
            require(in != null, "missing EmiModSortTemplate bytecode resource");
            ClassNode template = new ClassNode();
            new ClassReader(in).accept(template, 0);
            MethodNode helper = template.methods.stream()
                    .filter(x -> x.name.equals("orderNamespaceGroups") && x.desc.equals(HELPER_DESC))
                    .findFirst()
                    .orElseThrow(() -> new IllegalStateException(
                            "ReForging EMI mod sort: template method missing"));
            for (AbstractInsnNode insn : helper.instructions) {
                require(!(insn instanceof InvokeDynamicInsnNode),
                        "unexpected invokedynamic in EMI mod sort template");
                if (insn instanceof FieldInsnNode f) {
                    require(!TEMPLATE_OWNER.equals(f.owner), "unexpected field in EMI mod sort template");
                } else if (insn instanceof MethodInsnNode mi) {
                    require(!TEMPLATE_OWNER.equals(mi.owner), "unexpected self call in EMI mod sort template");
                } else if (insn instanceof LdcInsnNode l && l.cst instanceof Type t) {
                    require(!TEMPLATE_OWNER.equals(t.getInternalName()),
                            "unexpected self class literal in EMI mod sort template");
                }
                if (insn instanceof TypeInsnNode ti) {
                    require(!ti.desc.startsWith(TEMPLATE_OWNER),
                            "unexpected inner class in EMI mod sort template: " + ti.desc);
                }
            }
            return helper;
        } catch (IOException e) {
            throw new IllegalStateException("ReForging EMI mod sort: template load failed", e);
        }
    }

    private static AbstractInsnNode nextReal(AbstractInsnNode insn) {
        AbstractInsnNode cur = insn.getNext();
        while (cur != null && cur.getOpcode() < 0) {
            cur = cur.getNext();
        }
        return cur;
    }

    private static void require(boolean condition, String detail) {
        if (!condition) {
            throw new IllegalStateException("ReForging EMI mod sort: " + detail);
        }
    }
}
