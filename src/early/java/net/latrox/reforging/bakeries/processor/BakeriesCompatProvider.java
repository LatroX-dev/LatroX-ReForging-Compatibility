package net.latrox.reforging.bakeries.processor;
import java.util.*;import org.objectweb.asm.*;import org.objectweb.asm.tree.*;
import net.neoforged.neoforgespi.transformation.*;
public final class BakeriesCompatProvider implements ClassProcessorProvider {
 public void createProcessors(Context c,Collector out){out.add(new Processor());}
 public static final class Processor implements ClassProcessor {
  public ProcessorName name(){return new ProcessorName("reforging","bakeries_quality");}
  public Set<ProcessorName> runsBefore(){return Set.of(ClassProcessorIds.MIXIN);}
  public boolean handlesClass(SelectionContext c){return !c.empty()&&OriginalHashes.HASHES.containsKey(c.type().getInternalName());}
  public ComputeFlags processClass(TransformationContext c){
   String h=HexFormat.of().formatHex(c.initialSha256());
   if(!h.equals(OriginalHashes.HASHES.get(c.node().name)))throw new IllegalStateException("Unreviewed Bakeries class "+c.node().name+" "+h);
   int edits=rewrite(c.node());c.audit("Preserved "+edits+" ReForging Bakeries quality hooks from separate companion");
   return ComputeFlags.COMPUTE_FRAMES;
  }
 }
 public static synchronized int rewrite(ClassNode c){
  String n=c.name;
  if(!OriginalHashes.HASHES.containsKey(n))throw new IllegalArgumentException(n);
  if(n.endsWith("/MouldBlockItem")){
   int changes=0;
   for(MethodNode m:c.methods)if(m.name.equals("finishUsingItem")){
    int constructors=0;
    for(var ins:m.instructions.toArray())if(ins instanceof MethodInsnNode x&&x.owner.equals("net/minecraft/world/item/ItemStack")&&x.name.equals("<init>")){
     if(++constructors==2){InsnList hook=new InsnList();hook.add(new VarInsnNode(Opcodes.ALOAD,1));
      hook.add(new MethodInsnNode(Opcodes.INVOKESTATIC,"de/cadentem/quality_food/util/QualityUtils","getQuality","(Lnet/minecraft/world/item/ItemStack;)Lde/cadentem/quality_food/core/codecs/Quality;",false));
      hook.add(new MethodInsnNode(Opcodes.INVOKESTATIC,"net/latrox/reforging/bakeries/BlockQualityCompat","apply","(Lnet/minecraft/world/item/ItemStack;Lde/cadentem/quality_food/core/codecs/Quality;)Lnet/minecraft/world/item/ItemStack;",false));m.instructions.insert(ins,hook);changes++;}
    }if(constructors!=2)throw new IllegalStateException("Mould constructor count "+constructors);
   }if(changes!=1)throw new IllegalStateException("Mould method count "+changes);return changes;
  }
  boolean machine=n.contains("/recipe/")||n.contains("/blander/")||n.contains("/oven/")||n.contains("/toaster/")||n.contains("/moka_pot/")||n.contains("/tank/")||n.endsWith("/BreadKnifeItem");
  return machine?MachineEdits.transform(n+".class",c):BlockEdits.patch(n+".class",c);
 }
}
