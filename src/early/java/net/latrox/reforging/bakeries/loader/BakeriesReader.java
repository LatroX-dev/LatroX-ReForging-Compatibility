package net.latrox.reforging.bakeries.loader;
import java.io.*;import java.nio.file.*;import java.security.*;import java.util.*;
import net.neoforged.fml.jarcontents.JarContents;
import net.neoforged.fml.loading.moddiscovery.*;
import net.neoforged.neoforgespi.locating.*;
import com.electronwill.nightconfig.toml.TomlFormat;
/** In-memory descriptor adapter for the exact official file, never a rewritten JAR. */
public final class BakeriesReader implements IModFileReader {
 public static final String ORIGINAL_SHA="e0fd4ea10c532908829e46d4553683ab9de5087d871d4b53fe44d12ad2df2c55";
 public static final String DESCRIPTOR_SHA="0fa8df54edbcbcf41aa8048c452cf35be8d04ae6f11f6237a6c9ac534df30920";
 public int getPriority(){return 1100;}
 static String sha(byte[] bytes){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));}catch(Exception e){throw new IllegalStateException(e);}}
 public IModFile read(JarContents jar,ModFileDiscoveryAttributes attrs){
  try {
   if(!jar.containsFile("com/renyigesai/bakeries/common/items/MouldBlockItem.class")){
    var result=LowCodeMigration.read(jar,attrs,this);
    return result!=null ? result : NativeMixinDescriptors.read(jar,attrs);
   }
   byte[] raw=jar.readFile("META-INF/neoforge.mods.toml");
   if(raw==null||!sha(raw).equals(DESCRIPTOR_SHA))return null;
   if(!Files.isRegularFile(jar.getPrimaryPath())||!sha(Files.readAllBytes(jar.getPrimaryPath())).equals(ORIGINAL_SHA))throw new IllegalStateException("Unreviewed Bakeries JAR with broken original descriptor; review compatibility adapter");
   String text=new String(raw,java.nio.charset.StandardCharsets.UTF_8);
   text="modLoader=\"javafml\"\nloaderVersion=\"[11,12)\"\n"+text.replace("[${neo_version},)","[26.1.2.124,26.2)").replace("${minecraft_version_range}","[26.1.2]");
   var cfg=TomlFormat.instance().createParser().parse(new StringReader(text));
   var metadata=new ModJarMetadata();
   var result=new ModFile(NativeMixinDescriptors.bakeryContents(jar),metadata,file->{var wrapper=new NightConfigWrapper(cfg.unmodifiable());return new ModFileInfo((ModFile)file,wrapper,wrapper::setFile);},attrs.withReader(this));
   metadata.setModFile(result);
   org.slf4j.LoggerFactory.getLogger("ReForgingBakeriesReader").info("[REFORGING] Read exact official Bakeries descriptor with separate compatibility adapter; original file unchanged.");
   return result;
  }catch(IOException e){throw new UncheckedIOException(e);}
 }
}
