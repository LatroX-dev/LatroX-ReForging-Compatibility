package net.latrox.reforging.clientedge;
import org.objectweb.asm.*;import org.objectweb.asm.tree.*;
/** Use the original chef garment only when the zombie-specific texture is absent. */
public final class ChefTexturePatch implements Opcodes {
 public static final String TARGET="net/minecraft/client/renderer/entity/layers/VillagerProfessionLayer";
 public static final String HASH="a2bfbe0198b6f457a13cd7842d958cdf1aeb5378f6961218bd8bb1df5ce75bde";
 public static final String MISSING="chefsforblockheads:textures/entity/zombie_villager/profession/chef.png";
 public static final String PRESENT="chefsforblockheads:textures/entity/villager/profession/chef.png";
 private static final String ID="net/minecraft/resources/Identifier", RM="net/minecraft/server/packs/resources/ResourceManager";
 public static void rewrite(ClassNode node){
  var methods=node.methods.stream().filter(m->m.name.equals("getIdentifier")&&m.desc.equals("(Ljava/lang/String;L"+ID+";)L"+ID+";")).toList();
  if(methods.size()!=1)throw new IllegalStateException("Unexpected native villager texture accessor");
  var m=methods.getFirst();int sites=0;
  for(var n:m.instructions.toArray())if(n.getOpcode()==ARETURN){
   int original=m.maxLocals++,replacement=m.maxLocals++;var keep=new LabelNode();var c=new InsnList();
   c.add(new VarInsnNode(ASTORE,original));c.add(new LdcInsnNode(MISSING));c.add(new VarInsnNode(ALOAD,original));
   c.add(new MethodInsnNode(INVOKEVIRTUAL,ID,"toString","()Ljava/lang/String;",false));
   c.add(new MethodInsnNode(INVOKEVIRTUAL,"java/lang/String","equals","(Ljava/lang/Object;)Z",false));c.add(new JumpInsnNode(IFEQ,keep));
   resource(c,original);c.add(new JumpInsnNode(IFNE,keep));
   c.add(new LdcInsnNode(PRESENT));c.add(new MethodInsnNode(INVOKESTATIC,ID,"parse","(Ljava/lang/String;)L"+ID+";",false));c.add(new VarInsnNode(ASTORE,replacement));
   resource(c,replacement);c.add(new JumpInsnNode(IFEQ,keep));c.add(new VarInsnNode(ALOAD,replacement));c.add(new InsnNode(ARETURN));
   c.add(keep);c.add(new VarInsnNode(ALOAD,original));m.instructions.insertBefore(n,c);sites++;
  }
  if(sites!=1)throw new IllegalStateException("Expected one native texture return");
 }
 private static void resource(InsnList c,int local){
  c.add(new VarInsnNode(ALOAD,0));c.add(new FieldInsnNode(GETFIELD,TARGET,"resourceManager","L"+RM+";"));c.add(new VarInsnNode(ALOAD,local));
  c.add(new MethodInsnNode(INVOKEINTERFACE,RM,"getResource","(L"+ID+";)Ljava/util/Optional;",true));
  c.add(new MethodInsnNode(INVOKEVIRTUAL,"java/util/Optional","isPresent","()Z",false));
 }
}
