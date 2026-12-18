package net.latrox.reforging.emisearch.processor;

import java.util.HexFormat;
import java.util.Set;
import net.neoforged.neoforgespi.transformation.*;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;

/** Redirects only the audited reload-worker UI call; original archives stay intact. */
public final class EmiSearchReloadProvider implements ClassProcessorProvider, Opcodes {
    public static final String TARGET = "dev/emi/emi/runtime/EmiReloadManager$ReloadWorker";
    public static final String HASH = "3fa20d74c08a6da7b414afa6e16bc3cac6e85547f47535878a7bcfd28618f0c9";
    // Reviewed SEMI 1.1.24 baseline and PF-EMI 2.0.0+26.1.2 ReloadWorker UI update site.
    public static final Set<String> REVIEWED_HASHES = Set.of(
            HASH,
            "44689c5df2055a3991a999ab016936e2814ed645c49e40cf8ed665d6362c9672");
    public static final String WIDGET = "dev/emi/emi/screen/widget/EmiSearchWidget";
    public static final String HELPER = "net/latrox/reforging/emisearch/EmiSearchReloadCompat";

    @Override public void createProcessors(Context context, Collector collector) { collector.add(new Processor()); }
    public static final class Processor implements ClassProcessor {
        @Override public ProcessorName name() { return new ProcessorName("reforging", "emi_search_reload_thread"); }
        @Override public Set<ProcessorName> runsBefore() { return Set.of(ClassProcessorIds.MIXIN); }
        @Override public boolean handlesClass(SelectionContext context) {
            return !context.empty() && TARGET.equals(context.type().getInternalName())
                    && net.neoforged.fml.loading.FMLEnvironment.getDist().isClient();
        }
        @Override public ComputeFlags processClass(TransformationContext context) {
            verify(context.initialSha256());
            rewrite(context.node());
            context.audit("Complete the exact EMI search-widget reload update on the client thread before publishing reload completion");
            org.slf4j.LoggerFactory.getLogger("ReForgingEmiSearch").info(
                    "[REFORGING] Applied exact EMI search reload client-thread repair: " + context.node().name);
            return ComputeFlags.SIMPLE_REWRITE;
        }
    }

    public static void verify(byte[] hash) {
        if (!REVIEWED_HASHES.contains(HexFormat.of().formatHex(hash)))
            throw new IllegalStateException("Review ReForging EMI search reload repair after upstream class update");
    }

    public static void rewrite(ClassNode node) {
        if (!TARGET.equals(node.name)) throw new IllegalArgumentException(node.name);
        MethodNode run = node.methods.stream().filter(m -> m.name.equals("run") && m.desc.equals("()V"))
                .findFirst().orElseThrow();
        int matches = 0;
        for (var instruction : run.instructions) {
            if (instruction instanceof MethodInsnNode call && call.getOpcode() == INVOKEVIRTUAL
                    && call.owner.equals(WIDGET) && call.name.equals("update") && call.desc.equals("()V")) {
                call.setOpcode(INVOKESTATIC);
                call.owner = HELPER;
                call.desc = "(L" + WIDGET + ";)V";
                call.itf = false;
                matches++;
            }
        }
        if (matches != 1) throw new IllegalStateException("Expected one native EMI reload-widget update, found " + matches);
    }
}
