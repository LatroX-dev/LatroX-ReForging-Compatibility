package net.latrox.reforging.structures;
import java.io.*;
import java.util.*;
import net.minecraft.nbt.*;
/** Exact bundled-resource corrections only. Unknown overrides and saved worlds pass through. */
public final class SessionStructureRepair {
 public static final Map<String,String> HASHES=Map.of(
  "stoneholm:structure/abandoned_poi/v4/sidebed_bedroom.nbt","45c8063a2b1380a667895e057b1d8c93d4c7cc62caa315e559afe5f3513ed595",
  "stoneholm:structure/poi/v4/sidebed_bedroom.nbt","77916843f777b802fafb0a997b2fae2c3809957a4e03f8a851923a8be6c08965",
  "stoneholm:structure/poi/v4/tall_bedroom.nbt","78503d5f4716aab42a3b41ebd8de30c5c5dd621c4d0523f05610c0cf04f26421",
  "kaisyn:structure/village/sparse_jungle_polynesian/sparse_jungle_tiki_torch_1.nbt","1780b483f6374055e911f9fded9ad3261051bd0be3a389373de7be596242ae2c");
 public static boolean handles(String id){return HASHES.containsKey(id);}
 public static byte[] repair(String id,byte[] bytes)throws IOException{
  if(!handles(id)||!HASHES.get(id).equals(StructureRepair.sha(bytes)))return bytes;
  var root=NbtIo.readCompressed(new ByteArrayInputStream(bytes),NbtAccounter.unlimitedHeap());
  int edits=0;
  if(id.endsWith("sparse_jungle_tiki_torch_1.nbt")){
   var entities=root.getListOrEmpty("entities");
   if(entities.size()!=1||!(entities.get(0) instanceof CompoundTag e)||!e.keySet().equals(Set.of("blockPos","nbt","pos"))||!e.getCompoundOrEmpty("nbt").isEmpty())
    throw new IOException("Unexpected placeholder entity schema in "+id);
   entities.remove(0);edits++;
  }else{
   for(var tag:root.getListOrEmpty("blocks"))if(tag instanceof CompoundTag block){
    var n=block.getCompoundOrEmpty("nbt");
    if(!n.getStringOr("id","").equals("minecraft:jigsaw"))continue;
    if(n.getStringOr("pool","").equals("stoneholm:iron_golm")){n.putString("pool","stoneholm:iron_golem");edits++;}
    else if(n.getStringOr("pool","").equals("stoneholm:villager")){
     if(!n.getStringOr("target","").equals("stoneholm:connector"))throw new IOException("Unexpected villager connector in "+id);
     n.putString("pool","stoneholm:villagers");n.putString("target","minecraft:bottom");edits+=2;
    }
   }
  }
  if(edits!=(id.endsWith("tall_bedroom.nbt")?2:1))throw new IOException("Unexpected correction count in "+id+": "+edits);
  var out=new ByteArrayOutputStream();NbtIo.writeCompressed(root,out);return out.toByteArray();
 }
}
