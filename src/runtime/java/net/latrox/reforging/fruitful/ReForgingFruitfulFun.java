package net.latrox.reforging.fruitful;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.HexFormat;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.Mod;
@Mod("reforging_fruitful_compat")
public final class ReForgingFruitfulFun {
 public static final String ORIGINAL_SHA256="884047f59a69968fc97714f450fc6cd94d133019c6ddaa915583715288377b42";
 public ReForgingFruitfulFun(){verifyOriginal(ModList.get().getModFileById("fruitfulfun").getFile().getFilePath());}
 /** Use the native NeoForge version for the unresolved Fabric placeholder.
  * Pin the complete registered original archive as well as the early class hash. */
 public static void verifyOriginal(Path path){
  try(var input=Files.newInputStream(path)){
   var digest=MessageDigest.getInstance("SHA-256");byte[] buffer=new byte[65536];int n;
   while((n=input.read(buffer))!=-1)digest.update(buffer,0,n);
   String actual=HexFormat.of().formatHex(digest.digest());
   if(!ORIGINAL_SHA256.equals(actual))throw new IllegalStateException("FruitfulFun original archive changed; review ReForging compatibility. Expected CurseForge file 10373725, SHA256 "+ORIGINAL_SHA256+", actual "+actual);
  }catch(java.io.IOException|java.security.GeneralSecurityException e){throw new IllegalStateException("Cannot verify original FruitfulFun archive "+path,e);}
 }
}
