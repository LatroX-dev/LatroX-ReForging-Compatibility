package net.latrox.reforging.paxiaudit;
import java.util.*;
import net.neoforged.neoforgespi.transformation.*;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;
/** The vanilla KnownPacks handshake deliberately creates a separate built-in-only repository. */
public final class PaxiScopeProvider implements ClassProcessorProvider {
 public void createProcessors(Context context,Collector collector){collector.add(new Processor());}
 public static boolean isKnownPacksHandshake(Set<?> sources){
  boolean vanilla=false;
  for(Object source:sources){
   String name=source.getClass().getName();
   if(name.equals("net.minecraft.server.packs.repository.ServerPacksSource"))vanilla=true;
   else if(!name.equals("net.fabricmc.fabric.impl.resource.pack.ModResourcePackCreator"))return false;
  }
  return vanilla && StackWalker.getInstance().walk(s->s.anyMatch(f->
    f.getClassName().equals("net.minecraft.client.multiplayer.KnownPacksManager")&&f.getMethodName().equals("<init>")));
 }
 public static final class Processor implements ClassProcessor {
  public static final String TARGET="com/yungnickyoung/minecraft/paxi/mixin/MixinPackRepositoryNeoForge";
  public ProcessorName name(){return new ProcessorName("reforging","paxi_handshake_scope");}
  public Set<ProcessorName> runsBefore(){return Set.of(ClassProcessorIds.MIXIN);}
  public boolean handlesClass(SelectionContext c){return !c.empty()&&TARGET.equals(c.type().getInternalName());}
  public ComputeFlags processClass(TransformationContext c){
   if(!HexFormat.of().formatHex(c.initialSha256()).equals("dbef85abb807eb7a04a830eefcd637e8fe3825a8c32a2256190ee8bd4a7158fd"))throw new IllegalStateException("Paxi scope correction needs review after update");
   rewrite(c.node());c.audit("Scope Paxi deduplication to managed repositories; leave vanilla known-pack handshake untouched");
   return ComputeFlags.COMPUTE_FRAMES;
  }
  public static void rewrite(ClassNode node){
   int count=0;
   for(var m:node.methods)if(m.name.equals("paxi_removeDuplicatesInAvailableList")){
    var code=new InsnList();var original=new LabelNode();
    code.add(new VarInsnNode(Opcodes.ALOAD,0));
    code.add(new FieldInsnNode(Opcodes.GETFIELD,TARGET,"sources","Ljava/util/Set;"));
    code.add(new MethodInsnNode(Opcodes.INVOKESTATIC,"net/latrox/reforging/paxiaudit/PaxiScopeProvider","isKnownPacksHandshake","(Ljava/util/Set;)Z",false));
    code.add(new JumpInsnNode(Opcodes.IFEQ,original));code.add(new InsnNode(Opcodes.RETURN));code.add(original);
    m.instructions.insert(code);count++;
   }
   if(count!=1)throw new IllegalStateException("Expected one Paxi deduplication hook");
  }
 }
}
