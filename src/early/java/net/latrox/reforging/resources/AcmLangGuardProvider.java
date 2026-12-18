package net.latrox.reforging.resources;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import net.neoforged.neoforgespi.transformation.*;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;

/**
 * Repairs the exact double-comma JSON syntax typo in {@code another_config_manager} 1.1.0.0.0
 * language files ({@code en_us.json} and {@code it_it.json}) in memory as {@code ClientLanguage}
 * reads them, without bundling or modifying upstream archives. Passes all other packs and any
 * future fixed upstream versions through completely untouched.
 */
public final class AcmLangGuardProvider implements ClassProcessorProvider, Opcodes {
    public static final String TARGET = "net/minecraft/client/resources/language/ClientLanguage";
    public static final String RESOURCE = "net/minecraft/server/packs/resources/Resource";
    public static final String METHOD_NAME = "appendFrom";
    public static final String METHOD_DESC = "(Ljava/lang/String;Ljava/util/List;Ljava/util/Map;Ljava/util/Map;)V";
    public static final String SELF = "net/latrox/reforging/resources/AcmLangGuardProvider";
    public static final String PACK_ID = "mod/another_config_manager";
    public static final String EN_US_SHA = "6f3ae8a5b371998d35f84ec671b35ca16e225b5e8e5b3598e04d482459d2f6f7";
    public static final String IT_IT_SHA = "bfbdbd0769578cf68afe6dc4178203d6a9a6d058a781d6ddbeeed5f15f421fad";
    private static final Set<String> KNOWN_SHAS = Set.of(EN_US_SHA, IT_IT_SHA);

    @Override
    public void createProcessors(Context context, Collector collector) {
        collector.add(new Processor());
    }

    public static final class Processor implements ClassProcessor {
        @Override
        public ProcessorName name() {
            return new ProcessorName("reforging", "acm_lang_json_guard");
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
                    ? "Repair exact double-comma syntax typo in another_config_manager 1.1.0.0.0 lang JSON in memory"
                    : "ClientLanguage another_config_manager lang repair already present");
            return changed ? ComputeFlags.COMPUTE_FRAMES : ComputeFlags.SIMPLE_REWRITE;
        }
    }

    /** Pure-JDK stream adapter; safe in the early module with zero game classes loaded. */
    public static InputStream repair(InputStream original, String packId) throws IOException {
        if (!PACK_ID.equals(packId)) {
            return original;
        }
        byte[] bytes;
        try (InputStream src = original) {
            bytes = src.readAllBytes();
        }
        if (!KNOWN_SHAS.contains(sha256(bytes))) {
            return new ByteArrayInputStream(bytes);
        }
        String text = new String(bytes, StandardCharsets.UTF_8);
        String target = "\",,\n";
        int first = text.indexOf(target);
        if (first < 0 || text.indexOf(target, first + 1) >= 0) {
            return new ByteArrayInputStream(bytes);
        }
        String fixed = text.substring(0, first) + "\",\n" + text.substring(first + target.length());
        return new ByteArrayInputStream(fixed.getBytes(StandardCharsets.UTF_8));
    }

    public static boolean rewrite(ClassNode node) {
        require(TARGET.equals(node.name), "unexpected class");
        List<MethodNode> methods = node.methods.stream()
                .filter(m -> m.name.equals(METHOD_NAME) && m.desc.equals(METHOD_DESC))
                .toList();
        require(methods.size() == 1, "missing or ambiguous ClientLanguage.appendFrom");
        MethodNode method = methods.get(0);
        require((method.access & ACC_STATIC) != 0
                && (method.access & (ACC_ABSTRACT | ACC_NATIVE)) == 0,
                "changed ClientLanguage.appendFrom kind");

        MethodInsnNode openCall = null;
        int openCalls = 0;
        int alreadyHooked = 0;
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof MethodInsnNode m) {
                if (m.getOpcode() == INVOKEVIRTUAL && !m.itf
                        && m.owner.equals(RESOURCE) && m.name.equals("open") && m.desc.equals("()Ljava/io/InputStream;")) {
                    openCall = m;
                    openCalls++;
                } else if (m.getOpcode() == INVOKESTATIC && !m.itf
                        && m.owner.equals(SELF) && m.name.equals("repair")
                        && m.desc.equals("(Ljava/io/InputStream;Ljava/lang/String;)Ljava/io/InputStream;")) {
                    alreadyHooked++;
                }
            }
        }
        require(openCalls == 1 && openCall != null, "unexpected Resource.open site in ClientLanguage.appendFrom");
        if (alreadyHooked == 1) {
            return false;
        }
        require(alreadyHooked == 0, "duplicate ACM lang repair hook");

        AbstractInsnNode prev = prevCode(openCall);
        AbstractInsnNode next = nextCode(openCall);
        require(prev instanceof VarInsnNode v && v.getOpcode() == ALOAD && v.var == 5,
                "unexpected Resource local before Resource.open");
        require(next instanceof VarInsnNode s && s.getOpcode() == ASTORE && s.var == 6,
                "unexpected InputStream store after Resource.open");

        InsnList adapter = new InsnList();
        adapter.add(new VarInsnNode(ALOAD, 5));
        adapter.add(new MethodInsnNode(INVOKEVIRTUAL, RESOURCE, "sourcePackId", "()Ljava/lang/String;", false));
        adapter.add(new MethodInsnNode(INVOKESTATIC, SELF, "repair", "(Ljava/io/InputStream;Ljava/lang/String;)Ljava/io/InputStream;", false));
        method.instructions.insert(openCall, adapter);
        method.maxStack = Math.max(method.maxStack, 3);
        return true;
    }

    private static AbstractInsnNode prevCode(AbstractInsnNode node) {
        AbstractInsnNode cur = node.getPrevious();
        while (cur != null && cur.getOpcode() < 0) cur = cur.getPrevious();
        return cur;
    }

    private static AbstractInsnNode nextCode(AbstractInsnNode node) {
        AbstractInsnNode cur = node.getNext();
        while (cur != null && cur.getOpcode() < 0) cur = cur.getNext();
        return cur;
    }

    private static String sha256(byte[] data) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static void require(boolean condition, String detail) {
        if (!condition) {
            throw new IllegalStateException("ReForging ACM lang guard: " + detail);
        }
    }
}
