package net.latrox.reforging.fruitfulearly;
import java.util.*;
import net.neoforged.neoforgespi.transformation.*;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.ClassReader;
import java.security.MessageDigest;
import net.neoforged.fml.loading.FMLLoader;
import org.objectweb.asm.tree.*;

/** Own narrow API adaptation; original Fruitful Fun classes are never bundled. */
public final class FruitfulProvider implements ClassProcessorProvider {
 public static final String TRANSFER="snownee/fruits/mixin/jei/RecipeTransferManagerMixin";
 public static final String TRANSFER_HASH="7b9d5d87874af361d1db924761239aa24755d98f7200d17fd0b8eedbfa0a7217";
 public static final String JEI_TRANSFER="mezz/jei/library/recipes/RecipeTransferManager";
 public static final String JEI_LEGACY_HASH="ad2c3c5cdb98a549ae0d04c03f7ee6fc597f08d49c19d083be1b38b6a39d6000";
 public static final String JEI_CURRENT_HASH="b3ae19acc92aa524a8e2303a1208c43e2e1f1c2d64378e3e9002310f849affbf";
 public static final Set<String> JEI_CURRENT_HASHES=Set.of(
  JEI_CURRENT_HASH,
  "950e349b2bc3aa6b215869980cc8ba7696ce51bf701a985c85868de0683966fc");
 public static final String MENU="net/minecraft/world/inventory/MenuType";
 public static final String GET_MENU="(Lnet/minecraft/world/inventory/AbstractContainerMenu;)L"+MENU+";";
 public static final String LEGACY_HANDLER="(Ljava/lang/Class;L"+MENU+";Lmezz/jei/api/recipe/types/IRecipeType;)Ljava/util/Optional;";
 public static final String CURRENT_HANDLER="(Lnet/minecraft/world/inventory/AbstractContainerMenu;Lmezz/jei/api/recipe/types/IRecipeType;)Ljava/util/Optional;";
 public static final String TARGET="snownee/fruits/mixin/MixinPlugin";
 public static final String COOKING="snownee/fruits/mixin/fd/CookingPotRecipeMixin";
 public static final String HASH="69819ef06c000a96b9348450dc680e74425deffd6a8dfd8916f2165fbf543d5d";
 public static final String COOKING_HASH="4bb310d6d7e4733efc076d6dfc2fc73376a04fc9b343be281fbe3f4190e67131";
 public static final List<String> REPLACED=List.of("snownee.fruits.mixin.fd.CookingPotRecipeBuilderMixin","snownee.fruits.mixin.fd.CuttingBoardRecipeBuilderMixin");
 private static final String NN="net/minecraft/core/NonNullList";
 public void createProcessors(Context context,Collector collector){collector.add(new Processor());}
 public static final class Processor implements ClassProcessor {
  public ProcessorName name(){return new ProcessorName("reforging","fruitful_fd_native_adaptation");}
  public Set<ProcessorName> runsBefore(){return Set.of(ClassProcessorIds.MIXIN);}
  public boolean handlesClass(SelectionContext c){return !c.empty()&&(TARGET.equals(c.type().getInternalName())||COOKING.equals(c.type().getInternalName())||TRANSFER.equals(c.type().getInternalName()));}
  public ComputeFlags processClass(TransformationContext c){
   String target=c.type().getInternalName();
   if(target.equals(TRANSFER)){
    verifyTransfer(c.initialSha256());
    var jei=FMLLoader.getCurrent().getLoadingModList().getModFileById("jei");
    if(jei==null)return ComputeFlags.NO_REWRITE;
    try{
     if(!rewriteTransfer(c.node(),jei.getFile().getContents().readFile(JEI_TRANSFER+".class")))return ComputeFlags.NO_REWRITE;
    }catch(java.io.IOException ex){throw new IllegalStateException("Cannot inspect original JEI transfer contract",ex);}
    c.audit("Adapt Fruitful brewer menu normalization to the reviewed JEI transfer contract");
    org.slf4j.LoggerFactory.getLogger("ReForgingFruitfulJei").info("[REFORGING] Applied guarded Fruitful Fun / JEI brewer-transfer compatibility");
    return ComputeFlags.COMPUTE_FRAMES;
   }
   String expected=target.equals(TARGET)?HASH:target.equals(COOKING)?COOKING_HASH:null;
   if(expected==null||!expected.equals(HexFormat.of().formatHex(c.initialSha256())))throw new IllegalStateException("Fruitful Fun exact upstream class changed: "+target);
   if(target.equals(TARGET))rewritePlugin(c.node());else rewriteCooking(c.node());
   c.audit("Adapt exact original Fruitful Fun class in memory; no copied original implementation in companion");
   return ComputeFlags.COMPUTE_FRAMES;
  }
 }
 public static void rewritePlugin(ClassNode node){
  if(!TARGET.equals(node.name))throw new IllegalArgumentException(node.name);int changed=0;
  for(var m:node.methods)if(m.name.equals("shouldApplyMixin")&&m.desc.equals("(Ljava/lang/String;Ljava/lang/String;)Z")){
   var prefix=new InsnList();
   for(String name:REPLACED){var next=new LabelNode();prefix.add(new VarInsnNode(Opcodes.ALOAD,2));prefix.add(new LdcInsnNode(name));prefix.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL,"java/lang/String","equals","(Ljava/lang/Object;)Z",false));prefix.add(new JumpInsnNode(Opcodes.IFEQ,next));prefix.add(new InsnNode(Opcodes.ICONST_0));prefix.add(new InsnNode(Opcodes.IRETURN));prefix.add(next);}
   var rest=new LabelNode();prefix.add(new VarInsnNode(Opcodes.ALOAD,2));prefix.add(new LdcInsnNode(COOKING.replace('/','.')));prefix.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL,"java/lang/String","equals","(Ljava/lang/Object;)Z",false));prefix.add(new JumpInsnNode(Opcodes.IFEQ,rest));prefix.add(new MethodInsnNode(Opcodes.INVOKESTATIC,"net/latrox/reforging/fruitful/ModuleGatePlugin","configured","()Z",false));prefix.add(new InsnNode(Opcodes.IRETURN));prefix.add(rest);
   m.instructions.insert(prefix);changed++;
  }
  if(changed!=1)throw new IllegalStateException("Expected one original mixin gate");
 }
 public static void rewriteCooking(ClassNode node){
  if(!COOKING.equals(node.name))throw new IllegalArgumentException(node.name);
  int fields=0,reads=0,writes=0,unwraps=0,selectors=0;
  for(var f:node.fields)if(f.name.equals("inputItems")&&f.desc.equals("Ljava/util/List;")){
   f.desc="L"+NN+";";if(f.signature!=null)f.signature=f.signature.replace("Ljava/util/List<","L"+NN+"<");fields++;
  }
  for(var m:node.methods){
   if(m.visibleAnnotations!=null)for(var annotation:m.visibleAnnotations)if(annotation.desc.equals("Lorg/spongepowered/asm/mixin/injection/Inject;")){
    for(int i=0;i<annotation.values.size();i+=2)if(annotation.values.get(i).equals("method")){
     @SuppressWarnings("unchecked") var names=(List<String>)annotation.values.get(i+1);
     for(int n=0;n<names.size();n++)if(names.get(n).equals("matches(Lvectorwing/farmersdelight/refabricated/inventory/RecipeWrapper;Lnet/minecraft/world/level/Level;)Z")){
      names.set(n,"matches(Lnet/neoforged/neoforge/items/wrapper/RecipeWrapper;Lnet/minecraft/world/level/Level;)Z");selectors++;
     }
    }
   }
   for(var insn:m.instructions.toArray()){
    if(insn instanceof FieldInsnNode f&&f.owner.equals(COOKING)&&f.name.equals("inputItems")&&f.desc.equals("Ljava/util/List;")){
     f.desc="L"+NN+";";
     if(f.getOpcode()==Opcodes.GETFIELD)reads++;
     else if(f.getOpcode()==Opcodes.PUTFIELD){m.instructions.insertBefore(f,new MethodInsnNode(Opcodes.INVOKESTATIC,NN,"copyOf","(Ljava/util/Collection;)L"+NN+";",false));writes++;}
     else throw new IllegalStateException("Unexpected shadow access opcode");
    }
    if(insn instanceof TypeInsnNode t&&t.getOpcode()==Opcodes.INSTANCEOF&&t.desc.equals("snownee/kiwi/recipe/AlternativesIngredient")){
     // The original predicate is retained. NeoForge wraps Kiwi's custom value.
     var bridge=new InsnList();var direct=new LabelNode();
     bridge.add(new InsnNode(Opcodes.DUP));bridge.add(new TypeInsnNode(Opcodes.INSTANCEOF,"snownee/kiwi/recipe/CustomIngredientImpl"));bridge.add(new JumpInsnNode(Opcodes.IFEQ,direct));bridge.add(new TypeInsnNode(Opcodes.CHECKCAST,"snownee/kiwi/recipe/CustomIngredientImpl"));bridge.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL,"snownee/kiwi/recipe/CustomIngredientImpl","ingredient","()Lsnownee/kiwi/recipe/CustomIngredient;",false));bridge.add(direct);
     m.instructions.insertBefore(t,bridge);unwraps++;
    }
   }
  }
  if(fields!=1||reads!=2||writes!=1||unwraps!=1||selectors!=1)throw new IllegalStateException("Unexpected original cooking sites "+List.of(fields,reads,writes,unwraps,selectors));
 }
 public static void verifyTransfer(byte[] hash){
  if(!TRANSFER_HASH.equals(HexFormat.of().formatHex(hash)))throw new IllegalStateException("Fruitful Fun transfer mixin requires upstream review");
 }
 /** Retain the original wrapper on legacy JEI; normalize only the new private lookup result. */
 public static boolean rewriteTransfer(ClassNode node,byte[] originalJei){
  if(!TRANSFER.equals(node.name))throw new IllegalArgumentException(node.name);
  String hash;
  try{hash=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(originalJei));}
  catch(java.security.NoSuchAlgorithmException ex){throw new IllegalStateException(ex);}
  if(!JEI_LEGACY_HASH.equals(hash)&&!JEI_CURRENT_HASHES.contains(hash))throw new IllegalStateException("JEI transfer manager requires upstream review");
  var jei=new ClassNode();new ClassReader(originalJei).accept(jei,0);
  if(!JEI_TRANSFER.equals(jei.name))throw new IllegalStateException("Unexpected JEI transfer target");
  var wrappers=node.methods.stream().filter(m->m.name.equals("fruits$useVanillaBrewingStandMenuType")).toList();
  if(wrappers.size()!=1)throw new IllegalStateException("Expected one original Fruitful transfer wrapper");
  var wrapper=wrappers.getFirst();
  String oldDesc=LEGACY_HANDLER.replace(")Ljava/util/Optional;","Lcom/llamalad7/mixinextras/injector/wrapoperation/Operation;)Ljava/util/Optional;");
  if(!wrapper.desc.equals(oldDesc)||(wrapper.access&Opcodes.ACC_STATIC)!=0||wrapper.visibleAnnotations==null
    ||wrapper.visibleAnnotations.size()!=1||!wrapper.visibleAnnotations.getFirst().desc.equals("Lcom/llamalad7/mixinextras/injector/wrapmethod/WrapMethod;"))
   throw new IllegalStateException("Unexpected Fruitful transfer wrapper shape");
  var annotation=wrapper.visibleAnnotations.getFirst();
  int selected=0;
  for(int i=0;i<annotation.values.size();i+=2)if(annotation.values.get(i).equals("method")&&annotation.values.get(i+1).equals(List.of("getHandler")))selected++;
  if(selected!=1)throw new IllegalStateException("Unexpected Fruitful transfer selector");
  var handlers=jei.methods.stream().filter(m->m.name.equals("getHandler")).toList();
  var menus=jei.methods.stream().filter(m->m.name.equals("getMenuType")&&m.desc.equals(GET_MENU)).toList();
  if(handlers.size()!=1||menus.size()!=1)throw new IllegalStateException("Unexpected JEI transfer overloads");
  if(JEI_LEGACY_HASH.equals(hash)){
   if(!handlers.getFirst().desc.equals(LEGACY_HANDLER)||(menus.getFirst().access&Opcodes.ACC_STATIC)!=0)
    throw new IllegalStateException("Unexpected legacy JEI transfer contract");
   return false;
  }
  if(!handlers.getFirst().desc.equals(CURRENT_HANDLER)||(menus.getFirst().access&Opcodes.ACC_STATIC)==0)
   throw new IllegalStateException("Unexpected current JEI transfer contract");
  var at=new AnnotationNode("Lorg/spongepowered/asm/mixin/injection/At;");at.values=new ArrayList<>(List.of("value","RETURN"));
  var modify=new AnnotationNode("Lcom/llamalad7/mixinextras/injector/ModifyReturnValue;");
  modify.values=new ArrayList<>(List.of("method",List.of("getMenuType"+GET_MENU),"at",List.of(at),"require",1));
  wrapper.visibleAnnotations=new ArrayList<>(List.of(modify));
  wrapper.access|=Opcodes.ACC_STATIC;wrapper.desc="(L"+MENU+";)L"+MENU+";";wrapper.signature=null;
  wrapper.instructions.clear();wrapper.tryCatchBlocks.clear();wrapper.localVariables=null;
  wrapper.visibleLocalVariableAnnotations=null;wrapper.invisibleLocalVariableAnnotations=null;
  var same=new LabelNode();var code=wrapper.instructions;
  code.add(new VarInsnNode(Opcodes.ALOAD,0));
  code.add(new FieldInsnNode(Opcodes.GETSTATIC,"snownee/fruits/gadget/GadgetModule","BREWER_MENU","Lsnownee/kiwi/KiwiGO;"));
  code.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL,"snownee/kiwi/KiwiGO","getOrCreate","()Ljava/lang/Object;",false));
  code.add(new JumpInsnNode(Opcodes.IF_ACMPNE,same));
  code.add(new FieldInsnNode(Opcodes.GETSTATIC,MENU,"BREWING_STAND","L"+MENU+";"));code.add(new InsnNode(Opcodes.ARETURN));
  code.add(same);code.add(new VarInsnNode(Opcodes.ALOAD,0));code.add(new InsnNode(Opcodes.ARETURN));
  wrapper.maxLocals=1;wrapper.maxStack=2;
  return true;
 }

}
