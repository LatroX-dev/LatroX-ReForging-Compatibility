package net.latrox.reforging.fruitful;
import java.io.*;import java.nio.charset.StandardCharsets;import java.nio.file.*;import java.util.*;
import net.neoforged.fml.loading.FMLPaths;
import org.objectweb.asm.tree.ClassNode;import org.spongepowered.asm.mixin.extensibility.*;
import snownee.kiwi.shadowed.org.yaml.snakeyaml.LoaderOptions;import snownee.kiwi.shadowed.org.yaml.snakeyaml.Yaml;import snownee.kiwi.shadowed.org.yaml.snakeyaml.constructor.SafeConstructor;

/** Independently packaged adapter respecting the existing Kiwi module setting. */
public final class ModuleGatePlugin implements IMixinConfigPlugin {
 private boolean enabled=true;
 public static boolean enabled(Path path){
  if(!Files.isRegularFile(path))return true;LoaderOptions options=new LoaderOptions();options.setAllowDuplicateKeys(false);
  try(Reader reader=Files.newBufferedReader(path,StandardCharsets.UTF_8)){
   Object doc=new Yaml(new SafeConstructor(options)).load(reader);
   return !(doc instanceof Map<?,?> root&&root.get("modules") instanceof Map<?,?> modules&&Boolean.FALSE.equals(modules.get("farmersdelight")));
  }catch(IOException|RuntimeException failure){throw new IllegalStateException("Cannot read existing FruitfulFun module configuration: "+path,failure);}
 }
 public static boolean configured(){return enabled(FMLPaths.CONFIGDIR.get().resolve("fruitfulfun-common.yaml"));}
 public void onLoad(String pkg){enabled=configured();org.slf4j.LoggerFactory.getLogger("ReForgingFruitfulFun").info("[REFORGING] Separate FruitfulFun native FD cooking integration enabled="+enabled+"; cabinets/module unchanged");}
 public boolean shouldApplyMixin(String target,String mixin){return enabled;}
 public String getRefMapperConfig(){return null;}public void acceptTargets(Set<String>a,Set<String>b){}public List<String>getMixins(){return null;}
 public void preApply(String a,ClassNode b,String c,IMixinInfo d){}public void postApply(String a,ClassNode b,String c,IMixinInfo d){}
}
