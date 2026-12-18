package net.latrox.reforging.resources;
import java.util.*;import net.neoforged.neoforgespi.transformation.*;import org.objectweb.asm.Opcodes;import org.objectweb.asm.tree.*;
public final class ResourceProvider implements ClassProcessorProvider {
 public static final String EX="thedarkcolour/exdeorum/client/CompostColors",FZ="me/fzzyhmstrs/fzzy_config/util/platform/impl/PlatformUtils",PACK="net/minecraft/server/packs/AbstractPackResources",HELP="net/latrox/reforging/resources/ResourceDataAdapter";
 public static final String MODEL="net/minecraft/client/resources/model/ModelManager",ATLAS="net/minecraft/client/renderer/texture/atlas/SpriteSourceList",BLOCKS="net/minecraft/client/resources/model/BlockStateModelLoader";
 public static final Map<String,String> HASHES=Map.of(BLOCKS,"3f45971f168b4f00037b01319eb348a35b0f6e999477a10edd466e32cea0fe28",MODEL,"3f3e13bbbcf4c63e2d015807f45f8cd160c2388368ea0e5737d935786a989586",ATLAS,"8256e5a3abe5ec4c044ae90d48f355fed705551ffa6b0de97a68d9910332ef7c",EX,"52c4e619a07b1d9f461d36ab497dc9a0663f17ec93fbbe2f4ada8176e21e4b58",FZ,"d19e77b384349d4dcdc751211c6de8491818d365b707ef248658bed3615ed6f5",PACK,"45b6412620bb9f525542e70ed01f96903efe5ed53bd3be90ab5663d73f934201");
 public void createProcessors(Context c,Collector collector){collector.add(new Processor());}
 public static final class Processor implements ClassProcessor {
  public ProcessorName name(){return new ProcessorName("reforging","resource_data_schema");}
  public Set<ProcessorName> runsBefore(){return Set.of(ClassProcessorIds.MIXIN);}
  public boolean handlesClass(SelectionContext c){return !c.empty()&&HASHES.containsKey(c.type().getInternalName());}
  public ComputeFlags processClass(TransformationContext c){
   if(!HASHES.get(c.node().name).equals(HexFormat.of().formatHex(c.initialSha256())))throw new IllegalStateException("ReForging resource adapter source changed: "+c.node().name);
   rewrite(c.node());c.audit("Adapt exact legacy resource identifiers/metadata to the current native schema; preserve logging and upstream JARs");return ComputeFlags.COMPUTE_FRAMES;
  }
 }
 public static void rewrite(ClassNode node){int changes=0;
  for(MethodNode m:node.methods){
   for(var n:m.instructions.toArray())if(n instanceof MethodInsnNode call){
    if(node.name.equals(MODEL)&&m.name.equals("lambda$loadBlockModels$2")&&call.owner.equals("net/neoforged/neoforge/client/model/UnbakedModelParser")&&call.name.equals("parse")&&call.desc.equals("(Ljava/io/Reader;)Lnet/minecraft/client/resources/model/UnbakedModel;")){
     InsnList code=new InsnList();code.add(new VarInsnNode(Opcodes.ALOAD,1));code.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL,"net/minecraft/resources/Identifier","toString","()Ljava/lang/String;",false));code.add(new MethodInsnNode(Opcodes.INVOKESTATIC,"net/latrox/reforging/resources/SessionResourceAdapter","model","(Ljava/io/Reader;Ljava/lang/String;)Ljava/io/Reader;",false));code.add(new VarInsnNode(Opcodes.ALOAD,1));code.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL,"net/minecraft/resources/Identifier","toString","()Ljava/lang/String;",false));code.add(new MethodInsnNode(Opcodes.INVOKESTATIC,"net/latrox/reforging/resources/BakeriesResourceAdapter","model","(Ljava/io/Reader;Ljava/lang/String;)Ljava/io/Reader;",false));m.instructions.insertBefore(call,code);changes++;
    }else if(node.name.equals(BLOCKS)&&m.name.equals("lambda$loadBlockStates$2")&&call.owner.equals("net/minecraft/util/StrictJsonParser")&&call.name.equals("parse")&&call.desc.equals("(Ljava/io/Reader;)Lcom/google/gson/JsonElement;")){
     InsnList code=new InsnList();code.add(new VarInsnNode(Opcodes.ALOAD,2));code.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL,"net/minecraft/resources/Identifier","toString","()Ljava/lang/String;",false));code.add(new MethodInsnNode(Opcodes.INVOKESTATIC,"net/latrox/reforging/resources/BakeriesResourceAdapter","blockstate","(Ljava/io/Reader;Ljava/lang/String;)Ljava/io/Reader;",false));code.add(new VarInsnNode(Opcodes.ALOAD,2));code.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL,"net/minecraft/resources/Identifier","toString","()Ljava/lang/String;",false));code.add(new MethodInsnNode(Opcodes.INVOKESTATIC,"net/latrox/reforging/resources/PlacerResourceAdapter","blockstate","(Ljava/io/Reader;Ljava/lang/String;)Ljava/io/Reader;",false));m.instructions.insertBefore(call,code);changes++;
    }else if(node.name.equals(ATLAS)&&m.name.equals("load")&&call.owner.equals("net/minecraft/util/StrictJsonParser")&&call.name.equals("parse")&&call.desc.equals("(Ljava/io/Reader;)Lcom/google/gson/JsonElement;")){
     InsnList code=new InsnList();code.add(new VarInsnNode(Opcodes.ALOAD,1));code.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL,"net/minecraft/resources/Identifier","toString","()Ljava/lang/String;",false));code.add(new MethodInsnNode(Opcodes.INVOKESTATIC,"net/latrox/reforging/resources/SessionResourceAdapter","atlas","(Ljava/io/Reader;Ljava/lang/String;)Ljava/io/Reader;",false));m.instructions.insertBefore(call,code);changes++;
    }else if(node.name.equals(EX)&&m.name.equals("readColorEntries")&&call.owner.equals("net/minecraft/resources/Identifier")&&call.name.equals("fromNamespaceAndPath")){
     // Retain the namespace for the factory; normalize only this parser's legacy path.
     int path=m.maxLocals++;InsnList code=new InsnList();code.add(new VarInsnNode(Opcodes.ASTORE,path));code.add(new InsnNode(Opcodes.DUP));code.add(new VarInsnNode(Opcodes.ALOAD,path));code.add(new MethodInsnNode(Opcodes.INVOKESTATIC,HELP,"compostPath","(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;",false));m.instructions.insertBefore(call,code);changes++;
    }else if(node.name.equals(FZ)&&m.name.equals("customScopes")&&call.owner.equals("net/neoforged/neoforgespi/language/IModInfo")&&call.name.equals("getModProperties")){
     m.instructions.set(call,new MethodInsnNode(Opcodes.INVOKESTATIC,HELP,"properties","(Lnet/neoforged/neoforgespi/language/IModInfo;)Ljava/util/Map;",false));changes++;
    }else if(node.name.equals(PACK)&&m.name.equals("loadMetadata")&&call.owner.equals("net/minecraft/server/packs/resources/ResourceMetadata")&&call.name.equals("fromJsonStream")){
     InsnList code=new InsnList();code.add(new VarInsnNode(Opcodes.ALOAD,0));code.add(new MethodInsnNode(Opcodes.INVOKEINTERFACE,"net/minecraft/server/packs/PackResources","packId","()Ljava/lang/String;",true));code.add(new MethodInsnNode(Opcodes.INVOKESTATIC,HELP,"packMetadata","(Ljava/io/InputStream;Ljava/lang/String;)Ljava/io/InputStream;",false));m.instructions.insertBefore(call,code);changes++;
    }
   }
  }
  if(changes!=1)throw new IllegalStateException("Expected one exact adapter site in "+node.name+", got "+changes);
 }
}
