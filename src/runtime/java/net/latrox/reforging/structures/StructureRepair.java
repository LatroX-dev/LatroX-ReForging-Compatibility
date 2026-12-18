package net.latrox.reforging.structures;
import java.io.*;import java.security.*;import java.util.*;import java.util.concurrent.*;
import net.minecraft.resources.Identifier;import net.minecraft.server.packs.resources.ResourceManager;import net.minecraft.nbt.*;
/** Only the exact reviewed bundled resource bytes are adapted. World/user templates are never rewritten. */
public final class StructureRepair {
 private static final Set<String> repaired=ConcurrentHashMap.newKeySet();
 private static final Set<String> skipped=ConcurrentHashMap.newKeySet();
 public static int correctedCount(){return repaired.size();}
 public static boolean corrected(String resource){return repaired.contains(resource);}
 public static String[] correctedResources(){return repaired.stream().sorted().toArray(String[]::new);}
 public static InputStream open(ResourceManager manager,Identifier id)throws IOException {
  InputStream original=manager.open(id);if(!StructureHashes.ENTRIES.containsKey(id.toString())&&!SessionStructureRepair.handles(id.toString()))return original;
  try(original){return new ByteArrayInputStream(repair(id.toString(),original.readAllBytes()));}
 }
 public static byte[] repair(String id,byte[] bytes)throws IOException {
  var spec=StructureHashes.ENTRIES.get(id);if(spec==null){byte[] fixed=SessionStructureRepair.repair(id,bytes);if(fixed!=bytes)repaired.add(id);return fixed;}
  if(!sha(bytes).equals(spec.hash())){
   if(skipped.add(id))org.slf4j.LoggerFactory.getLogger("ReForgingStructures").info("[REFORGING] Structure override/new upstream preserved unchanged: "+id);return bytes;
  }
  byte[] result;
  if(spec.count()==0){
   try(var input=StructureRepair.class.getResourceAsStream("/reforging/structures/founten.nbt")){
    if(input==null)throw new IOException("Missing licensed original fountain replacement");result=input.readAllBytes();
    if(!sha(result).equals("7a55411dd5db1837e9f41fa8d3ba56d318bf9ed925fd3cafd5391ad69029aa9d"))throw new IOException("Unexpected original fountain replacement hash");
   }
  }else{
   var nbt=NbtIo.readCompressed(new ByteArrayInputStream(bytes),NbtAccounter.unlimitedHeap());
   int[] edits=new int[3];rewrite(nbt,edits);
   if(edits[0]!=spec.count()||edits[1]!=spec.swim()||edits[2]!=spec.step())throw new IOException("Structure attribute mismatch for "+id+": "+Arrays.toString(edits));
   var output=new ByteArrayOutputStream();NbtIo.writeCompressed(nbt,output);result=output.toByteArray();
  }
  repaired.add(id);return result;
 }
 public static void rewrite(Tag tag,int[] changes){
  if(tag instanceof CompoundTag c){
   for(String listKey:List.of("Attributes","attributes")){
    var list=c.getListOrEmpty(listKey);
    for(int i=list.size()-1;i>=0;i--)if(list.get(i) instanceof CompoundTag attr){
     for(String key:List.of("Name","id")){
      String old=attr.getStringOr(key,"");
      if(old.equals("forge:entity_gravity")){attr.putString(key,"minecraft:gravity");changes[0]++;}
      else if(old.equals("forge:swim_speed")){attr.putString(key,"neoforge:swim_speed");changes[1]++;}
      else if(old.equals("forge:step_height_addition")){
       String base=key.equals("Name")?"Base":"base";
       if(!attr.keySet().equals(Set.of(key,base))||attr.getDoubleOr(base,Double.NaN)!=0.0)throw new IllegalStateException("Non-neutral obsolete step-height modifier requires review");
       // Neutral addition has no effect. Keep each entity's current native step height;
       // mapping additive zero to the absolute minecraft:step_height would break movement.
       list.remove(i);changes[2]++;
      }
     }
    }
   }
   for(String key:c.keySet())rewrite(c.get(key),changes);
  }else if(tag instanceof ListTag l){for(Tag x:l)rewrite(x,changes);}
 }
 public static String sha(byte[] bytes){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));}catch(Exception e){throw new IllegalStateException(e);}}
}
