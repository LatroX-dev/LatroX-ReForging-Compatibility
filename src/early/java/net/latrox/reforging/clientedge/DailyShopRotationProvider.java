package net.latrox.reforging.clientedge;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import net.neoforged.neoforgespi.transformation.*;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.*;

/**
 * Adds deterministic daily offer rotation to the {@code shop_daily} Embers Questing shop chapter
 * so 6 offers rotate daily from its 24-entry pool on both client display ({@code ShopView.rows})
 * and server purchase validation ({@code ShopEngine.attempt}).
 *
 * <p>Preserves original entry indices for native cooldowns, shows the full pool in quest editor
 * mode, and leaves every other shop chapter completely untouched. Pure ASM in the early layer.
 */
public final class DailyShopRotationProvider implements ClassProcessorProvider, Opcodes {
    public static final String CLIENT_TARGET = "dev/tysontheember/embersquesting/client/ui/ShopView";
    public static final String CLIENT_METHOD_NAME = "rows";
    public static final String CLIENT_METHOD_DESC =
            "(Ldev/tysontheember/embersquesting/quest/Chapter;)Ljava/util/List;";
    public static final String CLIENT_HELPER_NAME = "reforging$filterDailyRows";
    public static final String CLIENT_HELPER_DESC = "(Ljava/lang/Object;Ljava/util/List;)Ljava/util/List;";

    public static final String SERVER_TARGET = "dev/tysontheember/embersquesting/server/ShopEngine";
    public static final String SERVER_METHOD_NAME = "attempt";
    public static final String SERVER_METHOD_DESC =
            "(Lnet/minecraft/server/level/ServerPlayer;Ldev/tysontheember/embersquesting/net/C2SShopPayload;)"
                    + "Ldev/tysontheember/embersquesting/server/ShopEngine$Result;";
    public static final String SERVER_RESULT_OWNER = "dev/tysontheember/embersquesting/server/ShopEngine$Result";
    public static final String SERVER_RESULT_DESC = "L" + SERVER_RESULT_OWNER + ";";
    public static final String SERVER_HELPER_NAME = "reforging$isDailyPurchaseAllowed";
    public static final String SERVER_HELPER_DESC = "(Ljava/lang/Object;)Z";

    public static final String TEMPLATE_OWNER = "net/latrox/reforging/clientedge/DailyShopRotationTemplate";
    public static final String TEMPLATE_RESOURCE = "/" + TEMPLATE_OWNER + ".class";

    @Override
    public void createProcessors(Context context, Collector collector) {
        collector.add(new Processor());
    }

    public static final class Processor implements ClassProcessor {
        @Override
        public ProcessorName name() {
            return new ProcessorName("reforging", "embers_daily_shop_rotation");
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
            return CLIENT_TARGET.equals(internal) || SERVER_TARGET.equals(internal);
        }

        @Override
        public ComputeFlags processClass(TransformationContext context) {
            ClassNode node = context.node();
            boolean changed;
            if (CLIENT_TARGET.equals(node.name)) {
                changed = rewriteClient(node);
                context.audit(changed
                        ? "Enable deterministic daily 6-of-24 offer rotation in ShopView.rows for shop_daily"
                        : "ShopView.rows daily rotation already present");
            } else {
                changed = rewriteServer(node);
                context.audit(changed
                        ? "Enforce deterministic daily 6-of-24 offer rotation in ShopEngine.attempt for shop_daily"
                        : "ShopEngine.attempt daily rotation guard already present");
            }
            return changed ? ComputeFlags.COMPUTE_FRAMES : ComputeFlags.SIMPLE_REWRITE;
        }
    }

    public static boolean rewriteClient(ClassNode node) {
        require(CLIENT_TARGET.equals(node.name), "unexpected client class: " + node.name);
        List<MethodNode> methods = node.methods.stream()
                .filter(m -> m.name.equals(CLIENT_METHOD_NAME) && m.desc.equals(CLIENT_METHOD_DESC))
                .toList();
        require(methods.size() == 1, "missing or ambiguous ShopView.rows");
        MethodNode m = methods.get(0);
        require((m.access & ACC_STATIC) != 0 && (m.access & (ACC_ABSTRACT | ACC_NATIVE)) == 0,
                "changed ShopView.rows method kind");

        boolean hasHelper = node.methods.stream()
                .anyMatch(x -> x.name.equals(CLIENT_HELPER_NAME) && x.desc.equals(CLIENT_HELPER_DESC));
        int returns = 0;
        int calls = 0;
        for (AbstractInsnNode insn : m.instructions) {
            if (insn.getOpcode() == ARETURN) {
                returns++;
            } else if (insn instanceof MethodInsnNode mi
                    && mi.getOpcode() == INVOKESTATIC
                    && CLIENT_TARGET.equals(mi.owner)
                    && CLIENT_HELPER_NAME.equals(mi.name)
                    && CLIENT_HELPER_DESC.equals(mi.desc)) {
                calls++;
            }
        }
        require(returns > 0, "no ARETURN in ShopView.rows");
        if (hasHelper && calls == returns) {
            return false;
        }
        require(!hasHelper && calls == 0, "partially applied ShopView daily rotation");

        MethodNode helper = loadTemplateMethod("filterDailyRows", CLIENT_HELPER_DESC);
        helper.name = CLIENT_HELPER_NAME;
        helper.access = ACC_PRIVATE | ACC_STATIC | ACC_SYNTHETIC;
        node.methods.add(helper);

        List<AbstractInsnNode> retNodes = new ArrayList<>();
        for (AbstractInsnNode insn : m.instructions) {
            if (insn.getOpcode() == ARETURN) {
                retNodes.add(insn);
            }
        }
        for (AbstractInsnNode ret : retNodes) {
            InsnList hook = new InsnList();
            // Stack has [List]; load Chapter, swap -> [Chapter, List], call filterDailyRows -> [List]
            hook.add(new VarInsnNode(ALOAD, 0));
            hook.add(new InsnNode(SWAP));
            hook.add(new MethodInsnNode(INVOKESTATIC, CLIENT_TARGET, CLIENT_HELPER_NAME, CLIENT_HELPER_DESC, false));
            m.instructions.insertBefore(ret, hook);
        }
        m.maxStack = Math.max(m.maxStack, 3);
        return true;
    }

    public static boolean rewriteServer(ClassNode node) {
        require(SERVER_TARGET.equals(node.name), "unexpected server class: " + node.name);
        List<MethodNode> methods = node.methods.stream()
                .filter(m -> m.name.equals(SERVER_METHOD_NAME) && m.desc.equals(SERVER_METHOD_DESC))
                .toList();
        require(methods.size() == 1, "missing or ambiguous ShopEngine.attempt");
        MethodNode m = methods.get(0);
        require((m.access & ACC_STATIC) != 0 && (m.access & (ACC_ABSTRACT | ACC_NATIVE)) == 0,
                "changed ShopEngine.attempt method kind");

        boolean hasHelper = node.methods.stream()
                .anyMatch(x -> x.name.equals(SERVER_HELPER_NAME) && x.desc.equals(SERVER_HELPER_DESC));
        boolean callsHelper = false;
        for (AbstractInsnNode insn : m.instructions) {
            if (insn instanceof MethodInsnNode mi
                    && mi.getOpcode() == INVOKESTATIC
                    && SERVER_TARGET.equals(mi.owner)
                    && SERVER_HELPER_NAME.equals(mi.name)
                    && SERVER_HELPER_DESC.equals(mi.desc)) {
                callsHelper = true;
            }
        }
        if (hasHelper && callsHelper) {
            return false;
        }
        require(!hasHelper && !callsHelper, "partially applied ShopEngine daily rotation");

        MethodNode helper = loadTemplateMethod("isDailyPurchaseAllowed", SERVER_HELPER_DESC);
        helper.name = SERVER_HELPER_NAME;
        helper.access = ACC_PRIVATE | ACC_STATIC | ACC_SYNTHETIC;
        node.methods.add(helper);

        LabelNode proceed = new LabelNode();
        InsnList guard = new InsnList();
        guard.add(new VarInsnNode(ALOAD, 1));
        guard.add(new MethodInsnNode(INVOKESTATIC, SERVER_TARGET, SERVER_HELPER_NAME, SERVER_HELPER_DESC, false));
        guard.add(new JumpInsnNode(IFNE, proceed));
        guard.add(new FieldInsnNode(GETSTATIC, SERVER_RESULT_OWNER, "LOCKED", SERVER_RESULT_DESC));
        guard.add(new InsnNode(ARETURN));
        guard.add(proceed);
        m.instructions.insert(guard);
        m.maxStack = Math.max(m.maxStack, 2);
        return true;
    }

    private static MethodNode loadTemplateMethod(String name, String desc) {
        MethodNode method;
        try (InputStream in = DailyShopRotationProvider.class.getResourceAsStream(TEMPLATE_RESOURCE)) {
            require(in != null, "missing DailyShopRotationTemplate bytecode resource");
            ClassNode template = new ClassNode();
            new ClassReader(in).accept(template, 0);
            method = template.methods.stream()
                    .filter(x -> x.name.equals(name) && x.desc.equals(desc))
                    .findFirst()
                    .orElseThrow(() -> new IllegalStateException(
                            "ReForging daily shop rotation: template method missing: " + name));
        } catch (IOException e) {
            throw new IllegalStateException("ReForging daily shop rotation: template load failed", e);
        }

        for (AbstractInsnNode insn : method.instructions) {
            require(!(insn instanceof InvokeDynamicInsnNode),
                    "unexpected invokedynamic in daily shop template: " + name);
            if (insn instanceof FieldInsnNode f) {
                require(!TEMPLATE_OWNER.equals(f.owner), "unexpected field in daily shop template: " + f.name);
            } else if (insn instanceof MethodInsnNode mi) {
                require(!TEMPLATE_OWNER.equals(mi.owner), "unexpected self call in daily shop template: " + mi.name);
            } else if (insn instanceof LdcInsnNode l && l.cst instanceof Type t) {
                require(!TEMPLATE_OWNER.equals(t.getInternalName()),
                        "unexpected self class literal in daily shop template");
            }
        }
        return method;
    }

    private static void require(boolean condition, String detail) {
        if (!condition) {
            throw new IllegalStateException("ReForging daily shop rotation: " + detail);
        }
    }
}
