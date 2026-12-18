package net.latrox.reforging.resources;
import java.io.*;import java.nio.file.*;import java.nio.charset.StandardCharsets;import java.security.MessageDigest;import java.util.*;
import net.neoforged.neoforgespi.language.IModInfo;
/** Only JDK and FML metadata types: safe in the early plugin layer on both sides. */
public final class ResourceDataAdapter {
 public static String compostPath(String namespace,String path){return "minecraft".equals(namespace)&&"chain".equals(path)?"iron_chain":path;}
 public static Map<String,Object> properties(IModInfo info){
  Map<String,Object> current=info.getModProperties();
  if(!"terralith".equals(info.getModId())||!current.isEmpty())return current;
  try{
   String actual=hash(Files.readAllBytes(info.getOwningFile().getFile().getFilePath()));
   if(!actual.equals("19ed00bc37e5fd5c5a6bf49d797b729c4084a2d687c51f7976ceb3d4b6117fd9"))throw new IllegalStateException("Terralith original changed; review metadata adapter");
   Object value=info.getConfig().getConfigElement("modproperties").orElse(Map.of());
   if(!(value instanceof Map<?,?> map))throw new IllegalStateException("Unexpected Terralith modproperties");
   Map<String,Object> result=new LinkedHashMap<>();map.forEach((key,v)->result.put((String)key,v));return Collections.unmodifiableMap(result);
  }catch(IOException e){throw new UncheckedIOException(e);}
 }
 public static InputStream packMetadata(InputStream original,String packId)throws IOException{
  if("mod/mcd_potion_core".equals(packId)){
   byte[] raw=original.readAllBytes();
   if(!hash(raw).equals("6bc7c8f4f07c5588cd29812e57c528ce107b5497204939eeb74aef46a519ee8d"))return new ByteArrayInputStream(raw);
   // FollowPotions declared 64 through 81. Keep both legacy fields and express that same range in the new schema.
   return new ByteArrayInputStream("{\"pack\":{\"pack_format\":81,\"supported_formats\":[64,81],\"description\":\"FollowPotions Mod resources\",\"min_format\":[64,0],\"max_format\":[81,0]}}".getBytes(StandardCharsets.UTF_8));
  }
  if(!"mod/repurposed_structures_farmers_delight_compat".equals(packId))return original;
  byte[] bytes=original.readAllBytes();
  if(!hash(bytes).equals("a9489a5714fbb3cd690b909198c8ef4f5712a294e14becec32e5faad992ae530"))throw new IOException("Repurposed FD original metadata changed; review schema adapter");
  // Preserve the upstream description and its exact declared supported range.
  return new ByteArrayInputStream(("{\"pack\":{\"description\":\"Repurposed Structures - Farmer's Delight v8\",\"pack_format\":26,\"supported_formats\":[0,1000000],\"min_format\":[0,0],\"max_format\":[1000000,0]}}").getBytes(StandardCharsets.UTF_8));
 }
 public static String hash(byte[] bytes){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));}catch(Exception e){throw new IllegalStateException(e);}}
}
