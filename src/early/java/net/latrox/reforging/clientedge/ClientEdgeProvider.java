package net.latrox.reforging.clientedge;

import java.util.*;
import net.neoforged.neoforgespi.transformation.*;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;

/** Exact upstream class repairs and reviewed exact sprite dimensions, in memory only. No game classes in this early module. */
public final class ClientEdgeProvider implements ClassProcessorProvider, Opcodes {
    public static final String EOE="net/mcreator/embersofextinction/network/EmbersOfExtinctionModVariables$PlayerVariablesSyncMessage";
    public static final String COLOR="thelm/jaopca/client/colors/ColorHandler";
    public static final String SPRITE="net/minecraft/client/renderer/texture/TextureAtlasSprite";
    private static final Map<String,String> BASE_HASHES=Map.of(
        EOE,"24796781f7aaa1add4f312154b02c07a337bc5cee3b4f198cc9588e00c3991a3",
        COLOR,"deb3832a64255f3c9768cb00127839aa65bdc856d4102e96a1e5e41a77d3e712",ChefTexturePatch.TARGET,ChefTexturePatch.HASH,AdaptiveScalePatch.TARGET,AdaptiveScalePatch.HASH,SpriteMipmapPatch.TARGET,SpriteMipmapPatch.HASH,AtlasScopePatch.TARGET,AtlasScopePatch.HASH);
    public static final Map<String,String> HASHES=allHashes();
    private static Map<String,String> allHashes(){
        var map=new HashMap<>(BASE_HASHES);
        HudLayoutPatch.HASHES.forEach((key,value)->{if(map.put(key,value)!=null)throw new IllegalStateException("Duplicate client target "+key);});
        return Map.copyOf(map);
    }
    @Override public void createProcessors(Context context, Collector collector){collector.add(new Processor());}
    public static final class Processor implements ClassProcessor {
        public ProcessorName name(){return new ProcessorName("reforging","client_runtime_edges");}
        public Set<ProcessorName> runsBefore(){return Set.of(ClassProcessorIds.MIXIN);}
        public boolean handlesClass(SelectionContext context){return !context.empty()&&HASHES.containsKey(context.type().getInternalName());}
        public ComputeFlags processClass(TransformationContext context){
            verify(context.node().name,context.initialSha256());
            rewrite(context.node());
            context.audit("Exact client compatibility and adaptive Auto-scale repair; original files unchanged");
            org.slf4j.LoggerFactory.getLogger("ReForgingClientEdges").info("[REFORGING] Applied exact separate client runtime repair: "+context.node().name);
            return ComputeFlags.COMPUTE_FRAMES;
        }
    }
    public static void verify(String name,byte[] hash){
        if(!Objects.equals(HASHES.get(name),HexFormat.of().formatHex(hash)))
            throw new IllegalStateException("ReForging client runtime repair requires upstream review: "+name);
    }
    static void require(boolean ok,String message){if(!ok)throw new IllegalStateException(message);}
    public static void rewrite(ClassNode node){
        if(node.name.equals(EOE))sessionGuard(node);
        else if(node.name.equals(COLOR))animationIndices(node);
        else if(node.name.equals(ChefTexturePatch.TARGET))ChefTexturePatch.rewrite(node);
        else if(node.name.equals(AdaptiveScalePatch.TARGET))AdaptiveScalePatch.rewrite(node);
        else if(node.name.equals(SpriteMipmapPatch.TARGET))SpriteMipmapPatch.rewrite(node);
        else if(node.name.equals(AtlasScopePatch.TARGET))AtlasScopePatch.rewrite(node);
        else if(HudLayoutPatch.HASHES.containsKey(node.name))HudLayoutPatch.rewrite(node);
        else throw new IllegalArgumentException("Unrelated class "+node.name);
    }
    static MethodNode method(ClassNode node,String name,String desc){
        return node.methods.stream().filter(m->m.name.equals(name)&&m.desc.equals(desc)).findFirst().orElseThrow();
    }
    static void sessionGuard(ClassNode node){
        var method=method(node,"lambda$handleData$0","(Lnet/neoforged/neoforge/network/handling/IPayloadContext;L"+EOE+";)V");
        int accesses=0;
        for(var ins:method.instructions)if(ins instanceof MethodInsnNode m&&m.owner.equals("net/neoforged/neoforge/network/handling/IPayloadContext")&&m.name.equals("player"))accesses++;
        require(accesses==3&&method.maxLocals==3,"Unexpected EOE payload body");
        require(method.instructions.iterator().hasNext(),"Missing original handler");
        // This lambda already runs on the client game thread. A queued old-session
        // packet must not update a new world/player or call context.player after logout.
        var code=new InsnList();var drop=new LabelNode();var valid=new LabelNode();
        code.add(new MethodInsnNode(INVOKESTATIC,"net/minecraft/client/Minecraft","getInstance","()Lnet/minecraft/client/Minecraft;",false));
        code.add(new VarInsnNode(ASTORE,3));
        code.add(new VarInsnNode(ALOAD,3));
        code.add(new FieldInsnNode(GETFIELD,"net/minecraft/client/Minecraft","player","Lnet/minecraft/client/player/LocalPlayer;"));
        code.add(new JumpInsnNode(IFNULL,drop));
        code.add(new VarInsnNode(ALOAD,3));
        code.add(new FieldInsnNode(GETFIELD,"net/minecraft/client/Minecraft","level","Lnet/minecraft/client/multiplayer/ClientLevel;"));
        code.add(new JumpInsnNode(IFNULL,drop));
        code.add(new VarInsnNode(ALOAD,3));
        code.add(new MethodInsnNode(INVOKEVIRTUAL,"net/minecraft/client/Minecraft","getConnection","()Lnet/minecraft/client/multiplayer/ClientPacketListener;",false));
        code.add(new VarInsnNode(ALOAD,0));
        code.add(new MethodInsnNode(INVOKEINTERFACE,"net/neoforged/neoforge/network/handling/IPayloadContext","listener","()Lnet/neoforged/neoforge/common/extensions/ICommonPacketListener;",true));
        code.add(new JumpInsnNode(IF_ACMPEQ,valid));
        code.add(drop);code.add(new InsnNode(RETURN));code.add(valid);
        method.instructions.insert(code);
        method.maxLocals=4;
    }
    static void animationIndices(ClassNode node){
        var method=method(node,"weightedAverageColor","(L"+SPRITE+";D)Lorg/joml/Vector4f;");
        MethodInsnNode count=null,pixel=null;TypeInsnNode cast=null;int countCalls=0,pixelCalls=0;
        for(var ins:method.instructions){
            if(ins instanceof TypeInsnNode t&&t.getOpcode()==CHECKCAST&&t.desc.equals("thelm/jaopca/mixins/SpriteContentsAccessor"))cast=t;
            if(ins instanceof MethodInsnNode m&&m.owner.equals("thelm/jaopca/mixins/SpriteContentsAccessor")&&m.name.equals("frameCount")){count=m;countCalls++;}
            if(ins instanceof MethodInsnNode m&&m.owner.equals(SPRITE)&&m.name.equals("getPixelRGBA")){pixel=m;pixelCalls++;}
        }
        require(countCalls==1&&pixelCalls==1&&cast!=null&&count.getPrevious()==cast&&method.maxLocals==11,"Unexpected JAOPCA animation sampler");
        require(count.getNext() instanceof VarInsnNode v&&v.getOpcode()==ISTORE&&v.var==5,"Unexpected frame-count storage");
        var y=pixel.getPrevious();var x=y.getPrevious();var frame=x.getPrevious();
        require(y instanceof VarInsnNode v&&v.var==9&&x instanceof VarInsnNode w&&w.var==8&&frame instanceof VarInsnNode f&&f.var==7,"Unexpected pixel coordinates");
        // Frame count is timeline length, not sprite-sheet length. Use actual
        // unique image indices (including sparse/ping-pong animation metadata).
        method.instructions.remove(cast);
        var code=new InsnList();
        code.add(new MethodInsnNode(INVOKEVIRTUAL,"net/minecraft/client/renderer/texture/SpriteContents","getUniqueFrames","()Lit/unimi/dsi/fastutil/ints/IntList;",false));
        code.add(new MethodInsnNode(INVOKEINTERFACE,"it/unimi/dsi/fastutil/ints/IntList","toIntArray","()[I",true));
        code.add(new VarInsnNode(ASTORE,11));code.add(new VarInsnNode(ALOAD,11));code.add(new InsnNode(ARRAYLENGTH));
        method.instructions.insertBefore(count,code);method.instructions.remove(count);
        method.instructions.insertBefore(frame,new VarInsnNode(ALOAD,11));
        method.instructions.insert(frame,new InsnNode(IALOAD));
        method.maxLocals=12;
    }
}
