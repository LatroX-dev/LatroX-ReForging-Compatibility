package net.latrox.reforging.amendments;

import java.util.*;
import net.neoforged.neoforgespi.transformation.*;
import org.objectweb.asm.*;
import org.objectweb.asm.commons.*;
import org.objectweb.asm.tree.*;

/** Adapts the reviewed original Amendments FD mixins to the installed FD26NeoVer API.
 * No foreign class bodies are bundled; original methods are transformed in memory. */
public final class CanvasSignCompatProcessor implements ClassProcessor, Opcodes {
    private static final String FD="vectorwing/farmersdelight/client/renderer/";
    private static final String HANG=FD+"HangingCanvasSignRenderer", NORMAL=FD+"CanvasSignRenderer";
    private static final String OLDH=FD+"state/HangingCanvasSignRenderState", OLDB=FD+"state/CanvasSignRenderState";
    private static final String SIGN="net/minecraft/client/renderer/blockentity/state/SignRenderState";
    private static final String MIX="net/mehvahdjukaar/amendments/mixins/";
    private static final String OPTIONAL="Lnet/mehvahdjukaar/moonlight/api/misc/OptionalMixin;";
    public static final Map<String,String> EXPECTED=Map.of(
        MIX+"CompatFarmersDelightHangingSignMixin","b92458aa9afcf7283ca0129d83338385b78b9200c2b9f5bfd995c51f9486a03d",
        MIX+"CompatFarmersDelightSignRendererMixin","545b5f643442e97ee133693ea409e9ef91ce0d1ed634fff27ae6e9455a38d047",
        MIX+"CompatFarmersDelightSignBlockMixin","019597012430d7a0fe43eb1c0099cdecb259240fc164ea2d24de7671f84ca54a");
    public static final Map<String,String> REVIEWED_302=Map.of(
        MIX+"CompatFarmersDelightHangingSignMixin","3ba37a925d97baa7321052231432e2a1ff6163b62041bc29b9f12313647451c4",
        MIX+"CompatFarmersDelightSignRendererMixin","01d16e243a2194cbce2d1e3fdd33bb6be839e47a20e46a56efa2d1e84d35add7",
        MIX+"CompatFarmersDelightSignBlockMixin","2d347e26d62910afca17258b662860e79800d9e9244bf645dd6428422b66a9da");
    @Override public ProcessorName name(){return new ProcessorName("reforging","amendments_canvas_sign_api");}
    @Override public Set<ProcessorName> runsBefore(){return Set.of(ClassProcessorIds.MIXIN);}
    @Override public boolean handlesClass(SelectionContext c){return !c.empty()&&EXPECTED.containsKey(c.type().getInternalName());}
    @Override public ComputeFlags processClass(TransformationContext c){
        String expected=EXPECTED.get(c.type().getInternalName());
        String actual=HexFormat.of().formatHex(c.initialSha256());
        require(expected!=null&&(expected.equals(actual)||REVIEWED_302.get(c.node().name).equals(actual)),"Original Amendments FD mixin changed; review this version-specific companion before updating: "+c.type()+" / "+actual);
        boolean modern=REVIEWED_302.get(c.node().name).equals(actual);
        require(optionalCount(c.node())==(modern?1:0),"Reviewed optional API guard changed");
        rewrite(c.node());
        c.audit("Adapted original Amendments canvas-sign mixin to FD26NeoVer renderer API");
        org.slf4j.LoggerFactory.getLogger("ReForgingAmendmentsCompat").info(
            "[REFORGING] Adapted Amendments canvas-sign renderer integration in memory; original JAR unchanged: "+c.type().getClassName());
        return !modern&&c.node().name.endsWith("SignBlockMixin")?ComputeFlags.NO_REWRITE:ComputeFlags.COMPUTE_MAXS;
    }
    private static void require(boolean condition,String message){if(!condition)throw new IllegalStateException(message);}
    public static void rewrite(ClassNode node){
        require(EXPECTED.containsKey(node.name),"Unexpected renderer mixin "+node.name);
        if(node.name.endsWith("SignBlockMixin")){
            adaptOptionalGuard(node,FD+"state/StandingCanvasSignRenderState",NORMAL+"$RenderState");
            return;
        }
        boolean hanging=node.name.endsWith("HangingSignMixin");
        String name=node.name;
        if(hanging){
            int removed=0;
            for(var it=node.methods.iterator();it.hasNext();){var method=it.next();
                if((method.access&ACC_BRIDGE)!=0&&method.name.equals("submit")&&method.desc.startsWith("(L"+OLDB+";")){it.remove();removed++;}
            }
            require(removed==1,"Expected one obsolete generic bridge");
        }
        var remapper=new Remapper(ASM9){@Override public String map(String n){return switch(n){
            case OLDH -> HANG+"$RenderState";
            case OLDB -> SIGN;
            case FD+"StandingCanvasSignRenderer" -> NORMAL;
            case FD+"state/StandingCanvasSignRenderState" -> NORMAL+"$RenderState";
            default -> n;
        };}};
        var mapped=new ClassNode(); node.accept(new ClassRemapper(mapped,remapper));
        // ClassRemapper remaps Type values but intentionally leaves String-valued
        // OptionalMixin guards alone. The installed FD port uses a nested RenderState.
        adaptOptionalGuard(mapped,hanging?FD+"AbstractCanvasSignRenderer":FD+"state/StandingCanvasSignRenderState",
                hanging?FD+"AbstractCanvasSignRenderer":NORMAL+"$RenderState");
        if(hanging){
            int shadow=0,calls=0;
            for(var method:mapped.methods){
                if(method.name.equals("getSignSprite")&&method.desc.equals("(Lnet/minecraft/world/item/DyeColor;)Lnet/minecraft/client/resources/model/sprite/SpriteId;")){
                    method.desc="(L"+HANG+"$RenderState;)Lnet/minecraft/client/resources/model/sprite/SpriteId;";shadow++;
                }
                for(var instruction:method.instructions.toArray())if(instruction instanceof MethodInsnNode call&&call.owner.equals(name)&&call.name.equals("getSignSprite")){
                    require(call.desc.equals("(Lnet/minecraft/world/item/DyeColor;)Lnet/minecraft/client/resources/model/sprite/SpriteId;"),"Unexpected getSignSprite contract");
                    var prior=call.getPrevious();
                    require(prior instanceof FieldInsnNode field&&field.owner.equals(HANG+"$RenderState")&&field.name.equals("color")&&field.getOpcode()==GETFIELD,"Expected old color extraction");
                    method.instructions.remove(prior);
                    call.desc="(L"+HANG+"$RenderState;)Lnet/minecraft/client/resources/model/sprite/SpriteId;";calls++;
                }
            }
            require(shadow==1&&calls==1,"Expected one sprite shadow and one state-based call");
        }
        int injection=0;
        Set<String> signatures=new HashSet<>();
        for(var method:mapped.methods){
            require(signatures.add(method.name+method.desc),"Duplicate mapped method "+method.name+method.desc);
            if(method.visibleAnnotations!=null)for(var annotation:method.visibleAnnotations){
                if(annotation.desc.equals("Lorg/spongepowered/asm/mixin/injection/Inject;")&&!method.name.equals("initEnhancedSign")){
                    var args=Type.getArgumentTypes(method.desc);
                    require(args[args.length-1].getInternalName().equals("org/spongepowered/asm/mixin/injection/callback/CallbackInfo"),"Expected CallbackInfo");
                    String descriptor=Type.getMethodDescriptor(Type.VOID_TYPE,Arrays.copyOf(args,args.length-1));
                    int index=annotation.values.indexOf("method"); require(index>=0,"Missing injection selector");
                    annotation.values.set(index+1,new ArrayList<>(List.of("extractRenderState"+descriptor)));injection++;
                }
            }
        }
        require(injection==1,"Expected one renderer-state extraction callback");
        // ClassNode is a public ASM tree. Copy the remapped tree into the loader's
        // existing node; keep identity so other registered processors see it.
        node.version=mapped.version;node.access=mapped.access;node.name=mapped.name;
        node.signature=mapped.signature;node.superName=mapped.superName;node.interfaces=mapped.interfaces;
        node.sourceFile=mapped.sourceFile;node.sourceDebug=mapped.sourceDebug;node.module=mapped.module;
        node.outerClass=mapped.outerClass;node.outerMethod=mapped.outerMethod;node.outerMethodDesc=mapped.outerMethodDesc;
        node.visibleAnnotations=mapped.visibleAnnotations;node.invisibleAnnotations=mapped.invisibleAnnotations;
        node.visibleTypeAnnotations=mapped.visibleTypeAnnotations;node.invisibleTypeAnnotations=mapped.invisibleTypeAnnotations;
        node.attrs=mapped.attrs;node.innerClasses=mapped.innerClasses;node.nestHostClass=mapped.nestHostClass;
        node.nestMembers=mapped.nestMembers;node.permittedSubclasses=mapped.permittedSubclasses;
        node.recordComponents=mapped.recordComponents;node.fields=mapped.fields;node.methods=mapped.methods;
    }
    private static int optionalCount(ClassNode node){
        if(node.invisibleAnnotations==null)return 0;
        return (int)node.invisibleAnnotations.stream().filter(a->OPTIONAL.equals(a.desc)).count();
    }
    private static void adaptOptionalGuard(ClassNode node,String oldType,String actualType){
        int count=0;
        if(node.invisibleAnnotations!=null)for(var annotation:node.invisibleAnnotations){
            if(!OPTIONAL.equals(annotation.desc))continue;
            require(++count==1&&annotation.values!=null&&annotation.values.size()==2
                    &&"value".equals(annotation.values.get(0))
                    &&oldType.replace('/','.').equals(annotation.values.get(1)),"Unexpected optional FD API guard");
            annotation.values.set(1,actualType.replace('/','.'));
        }
    }
}
