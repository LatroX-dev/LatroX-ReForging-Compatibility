package net.latrox.reforging.resources;
import java.io.*;import java.nio.charset.StandardCharsets;import java.util.*;
/** JDK-only narrow source adapters. No upstream JSON/model/texture is bundled. */
public final class SessionResourceAdapter {
 public static final Map<String,String> MODELS=Map.of("amendments:block/signs/sign_0","b784b8c2b32f1a61d47175d9d1272eb71ba4e28fc5153c1263936855aafec39c",
"amendments:block/signs/sign_1","47cbdda67a88ad0f71d3814516e540547f08fdc2a0b6aa0af8609f61af7deaea",
"amendments:block/signs/sign_2","1d4c04628c0dfc414c6a561d0b954f68026b3d896f0ecaf0fc12015cc7eefd7d",
"amendments:block/signs/sign_3","bd8637d6f92cddbe575c09c02f7a0899b477660fab11bf4141576c66fe240540",
"amendments:block/signs/sign_wall","f4d437ec537510c62fc0a566bd9f57c47ded8004943f511c3b3a1f15ccd69f65");
 public static Reader model(Reader reader,String id)throws IOException {
  String hash=MODELS.get(id);if(hash==null)return reader;
  String text=read(reader);if(!ResourceDataAdapter.hash(text.getBytes(StandardCharsets.UTF_8)).equals(hash))return new StringReader(text);
  // These original templates provide all their own geometry; inherited cube_top aliases
  // are unused by their faces. Complete the aliases without changing any face or UV.
  String marker="\"textures\": {";if(!text.contains(marker))throw new IOException("Reviewed sign schema changed");
  return new StringReader(text.replace(marker,marker+"\"side\":\"#1\",\"top\":\"#1\","));
 }
 public static Reader atlas(Reader reader,String id)throws IOException {
  if(!id.equals("minecraft:blocks"))return reader;
  String text=read(reader);if(!ResourceDataAdapter.hash(text.getBytes(StandardCharsets.UTF_8)).equals("10ba81315a0e74fa998bbc9301aeb1e54b49018cecd14f340e5d7e5b095a47a8"))return new StringReader(text);
  String marker="\"type\": \"directory\",\n      \"source\": \"entity\"";
  if(!text.contains(marker))throw new IOException("Reviewed NauTec atlas schema changed");
  return new StringReader(text.replace(marker,"\"type\": \"neoforge:namespaced_directory\",\n      \"namespace\": \"nautec\",\n      \"source\": \"entity\""));
 }
 private static String read(Reader r)throws IOException {StringWriter w=new StringWriter();r.transferTo(w);return w.toString();}
}
