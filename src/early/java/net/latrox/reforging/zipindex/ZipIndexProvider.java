package net.latrox.reforging.zipindex;

import java.util.*;
import net.neoforged.neoforgespi.transformation.*;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;

/** Exact Minecraft26.1.2 input guard; only archive enumeration is indexed. */
public final class ZipIndexProvider implements ClassProcessorProvider,Opcodes {
    public static final String TARGET="net/minecraft/server/packs/FilePackResources";
    public static final String SHA="06b062a5af7dd4f44507249e2cf4e1b167654e41d4eddab32cf06ad355750647";
    public static final String CLIENT_SHA="e91482d7bfd7c9007e39929c1b952e35880dbb0d018a604ba94de87039b02cb4";
    public void createProcessors(Context context,Collector collector){collector.add(new Processor());}
    public static final class Processor implements ClassProcessor {
        public ProcessorName name(){return new ProcessorName("reforging","zip_resource_enumeration");}
        public Set<ProcessorName> runsBefore(){return Set.of(ClassProcessorIds.MIXIN);}
        public boolean handlesClass(SelectionContext context){return !context.empty()&&TARGET.equals(context.type().getInternalName());}
        public ComputeFlags processClass(TransformationContext context){
            verify(context.initialSha256()); rewrite(context.node());
            context.audit("Prefix-preserving ZIP enumeration index; native validation/overlays unchanged");
            org.slf4j.LoggerFactory.getLogger("ReForgingZipIndex").info("[REFORGING] Applied exact prefix-preserving ZIP enumeration index");
            return ComputeFlags.COMPUTE_FRAMES;
        }
    }
    public static void verify(byte[] hash){if(!Set.of(SHA,CLIENT_SHA).contains(HexFormat.of().formatHex(hash)))throw new IllegalStateException("ReForging ZIP index needs upstream review: FilePackResources hash changed");}
    private static void require(boolean value,String message){if(!value)throw new IllegalStateException(message);}
    public static void rewrite(ClassNode node){
        require(TARGET.equals(node.name),"Wrong target");
        require(node.fields.stream().noneMatch(f->f.name.startsWith("reforging$")),"Index already installed");
        for (String name:List.of("getNamespaces","listResources")) {
            MethodNode method=node.methods.stream().filter(m->m.name.equals(name)).findFirst().orElseThrow();
            int zipLocal=name.equals("getNamespaces")?2:5;
            int enumLocal=name.equals("getNamespaces")?3:6;
            int prefixLocal=name.equals("getNamespaces")?5:8;
            MethodInsnNode call=null; VarInsnNode prefixStore=null; int calls=0;
            for(AbstractInsnNode ins:method.instructions){
                if(ins instanceof MethodInsnNode m&&m.owner.equals("java/util/zip/ZipFile")&&m.name.equals("entries")){call=m;calls++;}
                if(ins instanceof VarInsnNode v&&v.getOpcode()==ASTORE&&v.var==prefixLocal)prefixStore=v;
            }
            require(calls==1&&prefixStore!=null,"Unexpected enumeration/prefix body");
            require(call.getPrevious() instanceof VarInsnNode v&&v.getOpcode()==ALOAD&&v.var==zipLocal,"Unexpected zip source");
            require(call.getNext() instanceof VarInsnNode v&&v.getOpcode()==ASTORE&&v.var==enumLocal,"Unexpected enumeration local");
            AbstractInsnNode load=call.getPrevious(), store=call.getNext();
            method.instructions.remove(load);method.instructions.remove(store);method.instructions.remove(call);
            InsnList code=new InsnList();
            code.add(new VarInsnNode(ALOAD,zipLocal));code.add(new VarInsnNode(ALOAD,prefixLocal));
            code.add(new MethodInsnNode(INVOKESTATIC,TARGET,"reforging$entries","(Ljava/util/zip/ZipFile;Ljava/lang/String;)Ljava/util/Enumeration;",false));
            code.add(new VarInsnNode(ASTORE,enumLocal));method.instructions.insert(prefixStore,code);
        }
        ClassNode donor=new ClassNode();
        try(var stream=ZipIndexProvider.class.getResourceAsStream("CacheDonor.class")){require(stream!=null,"Missing cache donor");new ClassReader(stream).accept(donor,0);}
        catch(java.io.IOException ex){throw new IllegalStateException(ex);}
        List<FieldNode> fields=donor.fields.stream().filter(f->f.name.startsWith("reforging$")).toList();require(fields.size()==3,"Unexpected index fields");node.fields.addAll(fields);
        MethodNode cache=donor.methods.stream().filter(m->m.name.equals("reforging$entries")).findFirst().orElseThrow();
        for(AbstractInsnNode ins:cache.instructions){
            if(ins instanceof FieldInsnNode f&&f.owner.equals(donor.name))f.owner=TARGET;
            if(ins instanceof MethodInsnNode m&&m.owner.equals(donor.name))m.owner=TARGET;
        }
        cache.access=(cache.access&~ACC_PUBLIC)|ACC_PRIVATE;node.methods.add(cache);
    }
}
