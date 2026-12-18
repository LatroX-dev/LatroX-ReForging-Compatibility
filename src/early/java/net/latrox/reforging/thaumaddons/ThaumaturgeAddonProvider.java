package net.latrox.reforging.thaumaddons;

import java.util.HexFormat;
import java.util.Map;
import java.util.Set;
import net.neoforged.neoforgespi.transformation.*;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;

/** Adapts reviewed addon call sites to Thaumaturge 1.1's renamed native APIs. */
public final class ThaumaturgeAddonProvider implements ClassProcessorProvider, Opcodes {
    private static final String WAND = "com/leclowndu93150/thaumaturge/content/wands/WandVisHelper";
    private static final String NODE = "com/leclowndu93150/thaumaturge/content/aura/node/BlockEntityNode";
    private static final String APPLIED = "com/traverse/appliedthaumaturge/";
    private static final String BEES = "cy/jdkdigital/productivebees/compat/thaumaturge/ThaumaturgeNodes";
    public static final Map<String, String> HASHES = Map.of(
            APPLIED + "assembler/ArcaneAssemblerBlockEntity", "901bd29ad282f5724fc3da01f8f381f517e01eb96eb101f7f63cad0dea9fb234",
            APPLIED + "assembler/ArcanePlanCheck", "7bd65d5af4fb76aaf521d28074017c3b6df6bf36948d47c6ac55500dd51fde6e",
            APPLIED + "assembler/ArcaneVisPayment", "f741c4db1d503b08f39fc628f8b597648a76553f0fef549e1be635b489e17c37",
            APPLIED + "vis/VisRelayCharging", "ac7dcd07be1b34f9b9d387e4a888c7142e69fb30f0f756b4041f0e25b01b67fb",
            BEES, "95c1ec15f73a9ec722359e598dffcbb3d259f22d8725b55170ab92a0a4b59d70",
            WAND, "42ce7a6496e43d93a2d7f159a0f77f6f8ef1b46d291dfdb787928231e83bf4c2",
            NODE, "ea960c4d02851726f6ee95ca4eac76f118c91e5673e2c473ed4357fb263cda63");
    // Applied Thaumaturge 1.1.0 has the same reviewed native API renames.
    // Keep those original bytes intact instead of applying our legacy adapter twice.
    public static final Map<String, String> NATIVE_HASHES = Map.of(
            APPLIED + "assembler/ArcaneAssemblerBlockEntity", "6630b449ff1fb34122e8a7fb2575bd75ad30e285d84a3876ec8684ae5a30fa14",
            APPLIED + "assembler/ArcanePlanCheck", "adcd6d9df11f10377a3b37471d034af0a21149f4279cb40356c6de75d5ec49d2",
            APPLIED + "assembler/ArcaneVisPayment", "acea622ef290916014f7eb53e4ac7385d6ee1a77c9b2052768864f33632ccdcf",
            APPLIED + "vis/VisRelayCharging", "c63c6dc972dfde54797f1c49c7818673d6fbde9a6c4c2c430e61cef735edffc2");
    private static final Map<String, Integer> SITES = Map.of(
            APPLIED + "assembler/ArcaneAssemblerBlockEntity", 3,
            APPLIED + "assembler/ArcanePlanCheck", 1,
            APPLIED + "assembler/ArcaneVisPayment", 1,
            APPLIED + "vis/VisRelayCharging", 3,
            BEES, 1);

    private record Call(String owner, String name, String descriptor, int opcode) {}
    // Descriptors, centivis units, simulation/commit flags, and return meanings
    // are unchanged. payExact now uses upstream's atomic immutable charge write.
    private static final Map<Call, String> RENAMES = Map.of(
            new Call(WAND, "consumeAllVisRaw", "(Lnet/minecraft/world/item/ItemStack;Ljava/util/Map;Z)Z", INVOKESTATIC), "payExact",
            new Call(WAND, "getConsumptionModifier", "(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/resources/ResourceKey;Z)F", INVOKESTATIC), "costFactor",
            new Call(WAND, "getVis", "(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/resources/ResourceKey;)I", INVOKESTATIC), "storedIn",
            new Call(WAND, "getMaxVis", "(Lnet/minecraft/world/item/ItemStack;)I", INVOKESTATIC), "capacityOf",
            new Call(WAND, "addRealVis", "(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/resources/ResourceKey;IZ)I", INVOKESTATIC), "topUpCentivis",
            new Call(NODE, "getAspectsBase", "()Lcom/leclowndu93150/thaumaturge/api/aspect/AspectList;", INVOKEVIRTUAL), "capacity");

    @Override public void createProcessors(Context context, Collector collector) {
        collector.add(new Processor());
    }

    public static final class Processor implements ClassProcessor {
        @Override public ProcessorName name() { return new ProcessorName("reforging", "thaumaturge_addon_api"); }
        @Override public Set<ProcessorName> runsBefore() { return Set.of(ClassProcessorIds.MIXIN); }
        @Override public boolean handlesClass(SelectionContext context) {
            return !context.empty() && HASHES.containsKey(context.type().getInternalName());
        }
        @Override public ComputeFlags processClass(TransformationContext context) {
            verify(context.node().name, context.initialSha256());
            String actual = HexFormat.of().formatHex(context.initialSha256());
            if (actual.equals(NATIVE_HASHES.get(context.node().name))) {
                verifyNativeCalls(context.node());
                context.audit("Verified native Applied Thaumaturge 1.1 API calls; no legacy adapter rewrite needed");
                return ComputeFlags.NO_REWRITE;
            }
            if (!SITES.containsKey(context.node().name)) {
                context.audit("Verified the reviewed Thaumaturge 1.1 addon API implementation without modifying it");
                return ComputeFlags.NO_REWRITE;
            }
            rewrite(context.node());
            context.audit("Redirected exact Applied Thaumaturge/Productive Bees calls to renamed native Thaumaturge APIs");
            return ComputeFlags.SIMPLE_REWRITE;
        }
    }

    public static void verify(String name, byte[] sha256) {
        String expected = HASHES.get(name);
        String actual = HexFormat.of().formatHex(sha256);
        if (expected == null || (!expected.equals(actual) && !actual.equals(NATIVE_HASHES.get(name)))) {
            throw new IllegalStateException("Review ReForging Thaumaturge addon API compatibility after upstream update: " + name);
        }
    }

    public static void verifyNativeCalls(ClassNode node) {
        Integer expected = SITES.get(node.name);
        if (expected == null || !NATIVE_HASHES.containsKey(node.name)) {
            throw new IllegalArgumentException("Unrelated native Thaumaturge addon target " + node.name);
        }
        int nativeCalls = 0;
        for (MethodNode method : node.methods) {
            for (AbstractInsnNode instruction : method.instructions) {
                if (!(instruction instanceof MethodInsnNode call)) continue;
                Call key = new Call(call.owner, call.name, call.desc, call.getOpcode());
                if (RENAMES.containsKey(key)) {
                    throw new IllegalStateException("Reviewed native addon still calls a legacy API: " + node.name);
                }
                for (var rename : RENAMES.entrySet()) {
                    Call old = rename.getKey();
                    if (old.owner().equals(call.owner) && rename.getValue().equals(call.name)
                            && old.descriptor().equals(call.desc) && old.opcode() == call.getOpcode()) {
                        nativeCalls++;
                    }
                }
            }
        }
        if (nativeCalls != expected) {
            throw new IllegalStateException("Unexpected native Thaumaturge addon API call sites in " + node.name
                    + ": expected " + expected + ", found " + nativeCalls);
        }
    }

    public static void rewrite(ClassNode node) {
        Integer expected = SITES.get(node.name);
        if (expected == null) throw new IllegalArgumentException("Unrelated Thaumaturge addon target " + node.name);
        int changed = 0;
        for (MethodNode method : node.methods) {
            for (AbstractInsnNode instruction : method.instructions) {
                if (instruction instanceof MethodInsnNode call) {
                    String replacement = RENAMES.get(new Call(call.owner, call.name, call.desc, call.getOpcode()));
                    if (replacement != null) {
                        call.name = replacement;
                        changed++;
                    }
                }
            }
        }
        if (changed != expected) {
            throw new IllegalStateException("Unexpected Thaumaturge addon API call sites in " + node.name
                    + ": expected " + expected + ", found " + changed);
        }
    }
}
