package net.latrox.reforging.pluginmanifest;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.regex.Pattern;
import net.neoforged.neoforgespi.locating.IModFile;

/** JDK + FML types only: safe in the early LIBRARY module on both distributions. */
public final class PluginManifestRepair {
 public record Rule(String version,String hash,String line){}
 public static final Map<String,Rule> RULES=Map.of(
  "kubejs",new Rule("26.1.2-8.0.7","8c51050746a99d2536e2855bbbf71e2ef56706ed59bffd9fe1dd723194bad620","dev.latvian.mods.kubejs.integration.architectury.ArchitecturyIntegration architectury"),
  "jaopca",new Rule("6.0.2.2","728f94da66299ec0e9c4ff4babd71454b1b46358562414988f7ca6cc92019050","thelm.jaopca.compat.kubejs.JAOPCAKubeJSPlugin"),
  "exdeorum",new Rule("4.0","f945855fcc739c7fba964643b3b6ef050384c8f54b9182d6a27e02d8011d8bdd","thedarkcolour.exdeorum.compat.kubejs.ExDeorumKubeJsPlugin"),
  "ldlib2",new Rule("26.1.2.39","51c0f21b024afa353883aab430ea3d0be6fcbfc08d9c1fadbc796a353d3304c3","com.lowdragmc.lowdraglib2.integration.kjs.LDLibKubeJSPlugin")
 );
 public static byte[] repair(byte[] raw,String source,IModFile file,ClassLoader gameLoader)throws Exception{
  var rule=RULES.get(source);if(raw==null||rule==null)return raw;
  // A future or separately supplied real bridge must always win over this repair.
  String classPath=rule.line.split(" ",2)[0].replace('.','/')+".class";
  if(file.getContents().readFile(classPath)!=null||gameLoader.getResource(classPath)!=null)return raw;
  // JAOPCA 6.0.3.3 and 6.0.3.4 retain this exact stale declaration and still omit
  // the plugin class. Keep the manifest hash and real-bridge checks independent.
  boolean exactVersion=file.getModInfos().stream().anyMatch(info->info.getModId().equals(source)&&(info.getVersion().toString().equals(rule.version)
    || source.equals("ldlib2") && info.getVersion().toString().equals("26.1.2.42")
    || source.equals("jaopca") && (info.getVersion().toString().equals("6.0.3.3") || info.getVersion().toString().equals("6.0.3.4"))));
  if(!exactVersion||!HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(raw)).equals(rule.hash))return raw;
  var text=new String(raw,StandardCharsets.UTF_8);
  var pattern=Pattern.compile("(?m)^"+Pattern.quote(rule.line)+"(?:\\r?\\n|$)");
  var match=pattern.matcher(text);if(!match.find())throw new IllegalStateException("Verified manifest entry unexpectedly missing: "+source);
  String fixed=match.replaceFirst("");if(pattern.matcher(fixed).find())throw new IllegalStateException("Ambiguous duplicate manifest entry: "+source);
  org.slf4j.LoggerFactory.getLogger("ReForgingPluginManifests").info("[ReForging] Repaired stale "+source+" plugin declaration: omitted class is absent from this exact upstream build.");
  return fixed.getBytes(StandardCharsets.UTF_8);
 }
 private PluginManifestRepair(){}
}
