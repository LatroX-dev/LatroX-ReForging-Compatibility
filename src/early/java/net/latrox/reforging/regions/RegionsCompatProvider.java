package net.latrox.reforging.regions;

import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import net.neoforged.neoforgespi.transformation.ClassProcessor;
import net.neoforged.neoforgespi.transformation.ClassProcessorIds;
import net.neoforged.neoforgespi.transformation.ClassProcessorProvider;
import net.neoforged.neoforgespi.transformation.ProcessorName;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;

/** Keeps Regions Unexplored's removed-biome filtering attached to the 26.1.2 buffet screen. */
public final class RegionsCompatProvider implements ClassProcessorProvider {
    @Override public void createProcessors(Context context, Collector collector) {
        collector.add(new BuffetSelectorProcessor());
    }

    public static final class BuffetSelectorProcessor implements ClassProcessor {
        public static final String TARGET = "net/regions_unexplored/mixin/removals/BiomeListMixin";
        public static final String EXPECTED_SHA256 = "cee81e1780f1ebc11200a855d1b328ce31cd3929c3cca1736fc1baa33eb5db78";
        public static final String METHOD = "filterEntries(Ljava/lang/String;)V";
        public static final String OLD_INVOKE = "Lnet/minecraft/core/Registry;holders()Ljava/util/stream/Stream;";
        public static final String INVOKE = "Lnet/minecraft/core/Registry;listElements()Ljava/util/stream/Stream;";
        @Override public ProcessorName name() { return new ProcessorName("reforging", "regions_buffet_selector"); }
        @Override public Set<ProcessorName> runsBefore() { return Set.of(ClassProcessorIds.MIXIN); }
        @Override public boolean handlesClass(SelectionContext context) {
            return !context.empty() && TARGET.equals(context.type().getInternalName());
        }
        @Override public ComputeFlags processClass(TransformationContext context) {
            String hash=HexFormat.of().formatHex(context.initialSha256());
            if(!EXPECTED_SHA256.equals(hash)) throw new IllegalStateException(
                "ReForging Regions Unexplored buffet fix requires review after a mod update; unexpected BiomeListMixin SHA256 "+hash);
            rewrite(context.node());
            context.audit("Retargeted removed-biome filtering to filterEntries / Registry.listElements for Minecraft 26.1.2");
            org.slf4j.LoggerFactory.getLogger("ReForgingRegionsCompat").info(
                "[REFORGING] Corrected Regions Unexplored buffet biome-list hook; original JAR unchanged.");
            return ComputeFlags.SIMPLE_REWRITE;
        }
        public static void rewrite(ClassNode node) {
            if(!TARGET.equals(node.name)) throw new IllegalArgumentException("Unexpected mixin "+node.name);
            int hooks=0,selectors=0,invokes=0;
            for(var method:node.methods) {
                if(!method.name.equals("hideRemovedBiomes")) continue;
                if(!method.desc.equals("(Lnet/minecraft/core/Registry;Lcom/llamalad7/mixinextras/injector/wrapoperation/Operation;)Ljava/util/stream/Stream;"))
                    throw new IllegalStateException("Unexpected handler descriptor "+method.desc);
                for(var annotation:method.visibleAnnotations) {
                    if(!annotation.desc.equals("Lcom/llamalad7/mixinextras/injector/wrapoperation/WrapOperation;"))continue;
                    hooks++;
                    for(int i=0;i<annotation.values.size();i+=2) {
                        if("method".equals(annotation.values.get(i))) {
                            if(!List.of("<init>").equals(annotation.values.get(i+1)))throw new IllegalStateException("Unexpected original selector");
                            annotation.values.set(i+1,List.of(METHOD)); selectors++;
                        }
                        if("at".equals(annotation.values.get(i))) {
                            Object raw=annotation.values.get(i+1);
                            List<?> ats=raw instanceof AnnotationNode a ? List.of(a) : (List<?>)raw;
                            for(Object value:ats) {
                                var at=(AnnotationNode)value;
                                for(int j=0;j<at.values.size();j+=2) {
                                    if(!"target".equals(at.values.get(j)))continue;
                                    if(!OLD_INVOKE.equals(at.values.get(j+1)))throw new IllegalStateException("Unexpected original invoke target");
                                    at.values.set(j+1,INVOKE); invokes++;
                                }
                            }
                        }
                    }
                }
            }
            if(hooks!=1||selectors!=1||invokes!=1)throw new IllegalStateException("Expected one hook, method selector and invoke selector; found "+hooks+"/"+selectors+"/"+invokes);
        }
    }
}
