package net.latrox.reforging.structuretransform;
import java.util.*;import org.objectweb.asm.*;import org.objectweb.asm.tree.*;
import net.neoforged.neoforgespi.transformation.*;
public final class StructureProvider implements ClassProcessorProvider {
 public static final String TARGET="net/minecraft/world/level/levelgen/structure/templatesystem/loader/ResourceManagerTemplateSource";
 public void createProcessors(Context c,Collector o){o.add(new Processor());}
 public static final class Processor implements ClassProcessor {
  public ProcessorName name(){return new ProcessorName("reforging","original_structure_data");}
  public Set<ProcessorName> runsBefore(){return Set.of(ClassProcessorIds.MIXIN);}
  public boolean handlesClass(SelectionContext c){return !c.empty()&&c.type().getInternalName().equals(TARGET);}
  public ComputeFlags processClass(TransformationContext c){rewrite(c.node());c.audit("Exact-resource-hash guarded legacy gravity and original fountain data adapter");return ComputeFlags.COMPUTE_MAXS;}
 }
 public static void rewrite(ClassNode c){
  int edits=0;
  if(!c.name.equals(TARGET))throw new IllegalArgumentException(c.name);
  for(MethodNode m:c.methods)for(var ins:m.instructions.toArray())if(ins instanceof MethodInsnNode call&&call.owner.equals("net/minecraft/server/packs/resources/ResourceManager")&&call.name.equals("open")&&call.desc.equals("(Lnet/minecraft/resources/Identifier;)Ljava/io/InputStream;")){
   if(!m.name.equals("lambda$load$0"))throw new IllegalStateException("Changed Minecraft structure source callsite "+m.name);
   m.instructions.set(ins,new MethodInsnNode(Opcodes.INVOKESTATIC,"net/latrox/reforging/structures/StructureRepair","open","(Lnet/minecraft/server/packs/resources/ResourceManager;Lnet/minecraft/resources/Identifier;)Ljava/io/InputStream;",false));edits++;
  }if(edits!=1)throw new IllegalStateException("Expected exactly one structure resource stream hook, found "+edits);
 }
}
