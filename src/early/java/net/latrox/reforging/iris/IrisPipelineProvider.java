package net.latrox.reforging.iris;

import java.util.*;
import java.io.*;
import net.neoforged.neoforgespi.transformation.*;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;

/** Exact Iris 1.11.4 hook. Original JAR and logging remain unchanged. */
public final class IrisPipelineProvider implements ClassProcessorProvider, Opcodes {
    public static final String TARGET="net/irisshaders/iris/pipeline/IrisPipelines";
    public static final String HASH="cfc6ea9ec80f8ec9ae0f6cefaeca1ae62986dc1a984ca4edaea3b8cb4e5a5980";
    public static final String BIND="(Lcom/mojang/blaze3d/pipeline/RenderPipeline;Ljava/util/Map;Ljava/util/Map;)V";
    public void createProcessors(Context context, Collector collector) { collector.add(new Processor()); }
    public static final class Processor implements ClassProcessor {
        public ProcessorName name(){return new ProcessorName("reforging","known_iris_pipelines");}
        public Set<ProcessorName> runsBefore(){return Set.of(ClassProcessorIds.MIXIN);}
        public boolean handlesClass(SelectionContext c){return !c.empty()&&c.type().getInternalName().equals(TARGET);}
        public ComputeFlags processClass(TransformationContext c){
            verify(c.initialSha256()); rewrite(c.node());
            c.audit("Bind nine reviewed entity/particle pipelines through Iris API; preserve existing bindings");
            org.slf4j.LoggerFactory.getLogger("ReForgingIrisBridge").info("[REFORGING] Applied separate Iris pipeline compatibility bridge");
            return ComputeFlags.COMPUTE_FRAMES;
        }
    }
    public static void verify(byte[] hash){
        if(!HASH.equals(HexFormat.of().formatHex(hash))) throw new IllegalStateException("Iris pipeline bridge requires review for changed upstream class");
    }
    public static void rewrite(ClassNode node){
        if(!node.name.equals(TARGET))throw new IllegalArgumentException("Unrelated class");
        if(node.methods.stream().anyMatch(m->m.name.equals("reforging$bindKnown")))throw new IllegalStateException("Duplicate bridge");
        MethodNode target=node.methods.stream().filter(m->m.name.equals("getPipeline")&&m.desc.equals("(Lnet/irisshaders/iris/pipeline/IrisRenderingPipeline;Lcom/mojang/blaze3d/pipeline/RenderPipeline;)Lnet/irisshaders/iris/pipeline/programs/ShaderKey;")).findFirst().orElseThrow();
        for(String field:List.of("coreShaderMap","coreShaderMapShadow"))
            if(node.fields.stream().noneMatch(f->f.name.equals(field)&&f.desc.equals("Ljava/util/Map;")))throw new IllegalStateException("Missing map: "+field);
        ClassNode template=new ClassNode();
        try(InputStream in=IrisPipelineProvider.class.getResourceAsStream("/reforging-iris-template.bin")){
            if(in==null)throw new IOException("Missing template");new ClassReader(in).accept(template,0);
        }catch(IOException e){throw new UncheckedIOException(e);}
        MethodNode bind=template.methods.stream().filter(m->m.name.equals("reforging$bindKnown")&&m.desc.equals(BIND)).findFirst().orElseThrow();
        for(AbstractInsnNode i:bind.instructions){
            if(i instanceof MethodInsnNode m&&m.owner.equals(template.name))throw new IllegalStateException("Template self-reference");
            if(i instanceof FieldInsnNode f&&f.owner.equals(template.name))throw new IllegalStateException("Template field reference");
        }
        bind.access=ACC_PRIVATE|ACC_STATIC;node.methods.add(bind);
        InsnList code=new InsnList();code.add(new VarInsnNode(ALOAD,1));
        code.add(new FieldInsnNode(GETSTATIC,TARGET,"coreShaderMap","Ljava/util/Map;"));
        code.add(new FieldInsnNode(GETSTATIC,TARGET,"coreShaderMapShadow","Ljava/util/Map;"));
        code.add(new MethodInsnNode(INVOKESTATIC,TARGET,"reforging$bindKnown",BIND,false));
        target.instructions.insert(code);
    }
}
