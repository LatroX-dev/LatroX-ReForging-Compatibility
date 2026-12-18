package net.latrox.reforging.pluginmanifest;

import java.util.*;
import net.neoforged.neoforgespi.transformation.*;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;

/** A single exact-version read-site correction, not a logger/error-handler patch. */
public final class PluginManifestProvider implements ClassProcessorProvider {
 public static final String TARGET="dev/latvian/mods/kubejs/plugin/KubeJSPlugins";
 public static final String HASH="7d138e388f3ea922113aa4635f7c1e57a64a15c5dda8843a9d7d24f168e4813f";
 public void createProcessors(Context context,Collector collector){collector.add(new Processor());}
 public static final class Processor implements ClassProcessor,Opcodes {
  public ProcessorName name(){return new ProcessorName("reforging","kubejs_manifest_repair");}
  public Set<ProcessorName> runsBefore(){return Set.of(ClassProcessorIds.MIXIN);}
  public boolean handlesClass(SelectionContext c){return !c.empty()&&TARGET.equals(c.type().getInternalName());}
  public ComputeFlags processClass(TransformationContext c){
   if(!HASH.equals(HexFormat.of().formatHex(c.initialSha256())))throw new IllegalStateException("Review ReForging KubeJS manifest repair after upstream class update");
   var method=c.node().methods.stream().filter(m->m.name.equals("loadMod")&&m.desc.equals("(Ljava/lang/String;Lnet/neoforged/neoforgespi/locating/IModFile;Z)V")).findFirst().orElseThrow();
   int changed=0;
   for(var instruction:method.instructions.toArray()){
    if(instruction instanceof MethodInsnNode call&&call.owner.equals("net/neoforged/fml/jarcontents/JarContents")&&call.name.equals("readFile")&&call.desc.equals("(Ljava/lang/String;)[B")&&instruction.getPrevious() instanceof LdcInsnNode key&&key.cst.equals("kubejs.plugins.txt")){
     var code=new InsnList();code.add(new VarInsnNode(ALOAD,0));code.add(new VarInsnNode(ALOAD,1));code.add(new LdcInsnNode(Type.getObjectType(TARGET)));code.add(new MethodInsnNode(INVOKEVIRTUAL,"java/lang/Class","getClassLoader","()Ljava/lang/ClassLoader;",false));
     code.add(new MethodInsnNode(INVOKESTATIC,"net/latrox/reforging/pluginmanifest/PluginManifestRepair","repair","([BLjava/lang/String;Lnet/neoforged/neoforgespi/locating/IModFile;Ljava/lang/ClassLoader;)[B",false));method.instructions.insert(instruction,code);changed++;
    }
   }
   if(changed!=1)throw new IllegalStateException("Expected exactly one original plugin-manifest read site, got "+changed);
   c.audit("Repaired four proven dangling KubeJS manifest entries at read time; source/version/hash/absence guarded; original JARs unchanged");
   return ComputeFlags.COMPUTE_MAXS;
  }
 }
}
