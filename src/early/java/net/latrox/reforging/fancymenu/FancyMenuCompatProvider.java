package net.latrox.reforging.fancymenu;

import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.neoforged.neoforgespi.transformation.ClassProcessor;
import net.neoforged.neoforgespi.transformation.ClassProcessorIds;
import net.neoforged.neoforgespi.transformation.ClassProcessorProvider;
import net.neoforged.neoforgespi.transformation.ProcessorName;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.AnnotationNode;

/** Adapts FancyMenu's server-icon hooks to the renamed 26.1.2 render extraction methods. */
public final class FancyMenuCompatProvider implements ClassProcessorProvider {
    @Override public void createProcessors(Context context, Collector collector) {
        collector.add(new ServerEntrySelectorProcessor());
    }
    public static final class ServerEntrySelectorProcessor implements ClassProcessor {
        public static final String TARGET = "de/keksuccino/fancymenu/mixin/mixins/common/client/MixinOnlineServerEntry";
        public static final String EXPECTED_SHA256 = "bafec5f0bd47ab5a6d17b091b32c028ba99d300635d005d5281e62a988c2fd1d";
        public static final String NATIVE_SHA256 = "b4b82a625c4c46940c3b605d39d74756f53ea5c7369b8aaf39da735b1e605952";
        private static final Map<String,List<String>> HOOKS=Map.of(
            "onDrawIconFancyMenu",List.of("Lorg/spongepowered/asm/mixin/injection/Inject;","drawIcon","extractIcon(Lnet/minecraft/client/gui/GuiGraphicsExtractor;IILnet/minecraft/resources/Identifier;)V"),
            "onFillInRenderFancyMenu",List.of("Lcom/llamalad7/mixinextras/injector/WrapWithCondition;","renderContent","extractContent(Lnet/minecraft/client/gui/GuiGraphicsExtractor;IIZF)V")
        );
        @Override public ProcessorName name() { return new ProcessorName("reforging", "fancymenu_server_entry_selectors"); }
        @Override public Set<ProcessorName> runsBefore() { return Set.of(ClassProcessorIds.MIXIN); }
        @Override public boolean handlesClass(SelectionContext context) {
            return !context.empty() && TARGET.equals(context.type().getInternalName());
        }
        @Override public ComputeFlags processClass(TransformationContext context) {
            String hash=HexFormat.of().formatHex(context.initialSha256());
            if(NATIVE_SHA256.equals(hash)) {
                verifyNative(context.node());
                context.audit("Verified native FancyMenu 3.10 extraction selectors; no compatibility rewrite needed");
                return ComputeFlags.NO_REWRITE;
            }
            if(!EXPECTED_SHA256.equals(hash))throw new IllegalStateException(
                "ReForging FancyMenu server-list fix requires review after a mod update; unexpected MixinOnlineServerEntry SHA256 "+hash);
            rewrite(context.node());
            context.audit("Retargeted FancyMenu server-icon hooks to extractIcon/extractContent for Minecraft 26.1.2");
            org.slf4j.LoggerFactory.getLogger("ReForgingFancyMenuCompat").info(
                "[REFORGING] Corrected FancyMenu server-list render method selectors; original JAR unchanged.");
            return ComputeFlags.SIMPLE_REWRITE;
        }
        public static void verifyNative(ClassNode node) {
            if(!TARGET.equals(node.name))throw new IllegalArgumentException("Unexpected mixin "+node.name);
            int checked=0;
            for(var method:node.methods) {
                var hook=HOOKS.get(method.name);if(hook==null)continue;
                String descriptor=method.name.equals("onDrawIconFancyMenu")
                    ? "(Lnet/minecraft/client/gui/GuiGraphicsExtractor;IILnet/minecraft/resources/Identifier;Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfo;)V"
                    : "(Lnet/minecraft/client/gui/GuiGraphicsExtractor;IIIII)Z";
                require(method.desc.equals(descriptor) && method.access==org.objectweb.asm.Opcodes.ACC_PRIVATE,
                    "Unexpected native handler shape: "+method.name);
                require(method.visibleAnnotations!=null && method.visibleAnnotations.size()==1,
                    "Unexpected native handler annotations: "+method.name);
                AnnotationNode annotation=method.visibleAnnotations.get(0);
                require(annotation.desc.equals(hook.get(0)),"Unexpected native injection type: "+method.name);
                String selector=method.name.equals("onDrawIconFancyMenu")?"extractIcon":"extractContent";
                require(List.of(selector).equals(value(annotation,"method")),"Unexpected native selector: "+method.name);
                Object at=value(annotation,"at");
                require(at instanceof List<?> points && points.size()==1 && points.get(0) instanceof AnnotationNode,
                    "Unexpected native injection point: "+method.name);
                AnnotationNode point=(AnnotationNode)((List<?>)at).get(0);
                require(point.desc.equals("Lorg/spongepowered/asm/mixin/injection/At;"),"Unexpected native At annotation");
                if(method.name.equals("onDrawIconFancyMenu")) {
                    require("HEAD".equals(value(point,"value")) && Boolean.TRUE.equals(value(annotation,"cancellable")),
                        "Unexpected native icon cancellation hook");
                } else {
                    require("INVOKE".equals(value(point,"value"))
                            && "Lnet/minecraft/client/gui/GuiGraphicsExtractor;fill(IIIII)V".equals(value(point,"target")),
                        "Unexpected native fill hook");
                }
                checked++;
            }
            require(checked==2,"Expected two verified native FancyMenu hooks; found "+checked);
        }
        private static Object value(AnnotationNode annotation,String key) {
            Object found=null;int count=0;
            if(annotation.values!=null)for(int i=0;i<annotation.values.size();i+=2) {
                if(key.equals(annotation.values.get(i))){found=annotation.values.get(i+1);count++;}
            }
            require(count==1,"Missing or duplicate native annotation value: "+key);
            return found;
        }
        private static void require(boolean condition,String message) {
            if(!condition)throw new IllegalStateException("ReForging FancyMenu native compatibility: "+message);
        }
        public static void rewrite(ClassNode node) {
            if(!TARGET.equals(node.name))throw new IllegalArgumentException("Unexpected mixin "+node.name);
            int changed=0;
            for(var method:node.methods) {
                var hook=HOOKS.get(method.name);if(hook==null)continue;
                for(var annotation:method.visibleAnnotations) {
                    if(!hook.get(0).equals(annotation.desc))continue;
                    for(int i=0;i<annotation.values.size();i+=2) {
                        if(!"method".equals(annotation.values.get(i)))continue;
                        if(!List.of(hook.get(1)).equals(annotation.values.get(i+1)))throw new IllegalStateException("Unexpected original selector on "+method.name);
                        annotation.values.set(i+1,List.of(hook.get(2)));changed++;
                    }
                }
            }
            if(changed!=2)throw new IllegalStateException("Expected two FancyMenu server-list selector changes; found "+changed);
        }
    }
}
