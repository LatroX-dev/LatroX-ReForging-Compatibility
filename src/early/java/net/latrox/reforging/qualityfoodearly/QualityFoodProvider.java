package net.latrox.reforging.qualityfoodearly;
import java.util.*;
import net.neoforged.neoforgespi.transformation.*;
import org.objectweb.asm.tree.*;

/** Exact original QF2.4.5 hook corrected before Mixin resolves its target. */
public final class QualityFoodProvider implements ClassProcessorProvider {
 public static final String TARGET="de/cadentem/quality_food/mixin/sophisticatedcore/RecipeHelperMixin";
 public static final String HASH="4b012cd2d586a733f7824d33c0f4df361e11939fea486132247a262375e824c0";
 public static final String SELECTOR="lambda$getUncompactResultItems$0(Lnet/minecraft/world/inventory/CraftingContainer;Lnet/minecraft/world/item/crafting/RecipeHolder;)Lnet/minecraft/world/item/ItemStack;";
 public void createProcessors(Context context,Collector collector){collector.add(new Processor());}
 public static final class Processor implements ClassProcessor {
  public ProcessorName name(){return new ProcessorName("reforging","quality_food_sophisticated_selector");}
  public Set<ProcessorName> runsBefore(){return Set.of(ClassProcessorIds.MIXIN);}
  public boolean handlesClass(SelectionContext c){return !c.empty()&&TARGET.equals(c.type().getInternalName());}
  public ComputeFlags processClass(TransformationContext c){
   if(!HASH.equals(HexFormat.of().formatHex(c.initialSha256())))throw new IllegalStateException("Quality Food Sophisticated mixin changed; review/remove version-specific ReForging compatibility");
   rewrite(c.node());c.audit("Qualified exact current Sophisticated uncompacting lambda; quality code retained");
   org.slf4j.LoggerFactory.getLogger("ReForgingQualityFood").info("[REFORGING] Corrected original Quality Food Sophisticated uncompacting selector in memory; original JAR unchanged");
   return ComputeFlags.SIMPLE_REWRITE;
  }
 }
 public static void rewrite(ClassNode node){
  if(!TARGET.equals(node.name))throw new IllegalArgumentException(node.name);int changes=0;
  for(var m:node.methods)if(m.name.equals("quality_food$applyQualityUncompacting")&&m.visibleAnnotations!=null)
   for(var a:m.visibleAnnotations)if(a.desc.equals("Lcom/llamalad7/mixinextras/injector/ModifyReturnValue;")){
    int index=a.values.indexOf("method");if(index<0||!List.of("lambda$getUncompactResultItems$1").equals(a.values.get(index+1)))throw new IllegalStateException("Unexpected uncompacting selector");
    a.values.set(index+1,List.of(SELECTOR));changes++;
   }
  if(changes!=1)throw new IllegalStateException("Expected exactly one uncompacting selector, got "+changes);
 }
}
