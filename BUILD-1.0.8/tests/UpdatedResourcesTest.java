import java.io.*;
import java.lang.reflect.Proxy;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.zip.*;
import com.google.gson.*;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import org.objectweb.asm.tree.analysis.*;
import net.neoforged.fml.jarcontents.JarContents;
import net.neoforged.neoforgespi.locating.IModFile;
import net.neoforged.neoforgespi.transformation.ClassProcessor;
import net.latrox.reforging.pluginmanifest.*;
import net.latrox.reforging.clientedge.AtlasScopeTemplate;
import net.latrox.reforging.resources.SessionResourceAdapter;

public final class UpdatedResourcesTest {
    static final List<String> evidence=new ArrayList<>();
    static void check(boolean ok,String label){if(!ok)throw new AssertionError(label);evidence.add(label);}
    static byte[] read(Path jar,String name)throws Exception{try(var z=new ZipFile(jar.toFile())){return z.getInputStream(z.getEntry(name)).readAllBytes();}}
    public static void main(String[] args)throws Exception{
        Path kube=Path.of(args[0]),nautec=Path.of(args[1]);
        byte[] raw=read(kube,PluginManifestProvider.TARGET+".class");var node=new ClassNode();new ClassReader(raw).accept(node,0);
        var hash=MessageDigest.getInstance("SHA-256").digest(raw);
        check(HexFormat.of().formatHex(hash).equals(PluginManifestProvider.HASH),"KubeJS8.0.8 plugin loader exactly matches accepted class");
        new PluginManifestProvider.Processor().processClass(new ClassProcessor.TransformationContext(Type.getObjectType(node.name),node,false,(m,a)->{},()->hash));
        var writer=new ClassWriter(ClassWriter.COMPUTE_MAXS);node.accept(writer);var emitted=new ClassNode();new ClassReader(writer.toByteArray()).accept(emitted,0);
        for(var m:emitted.methods)if((m.access&(Opcodes.ACC_ABSTRACT|Opcodes.ACC_NATIVE))==0)new Analyzer<>(new BasicVerifier()).analyze(emitted.name,m);
        check(true,"Existing manifest read-site transform verifies against actual8.0.8 class");
        byte[] manifest=read(kube,"kubejs.plugins.txt");
        check(!new String(manifest,java.nio.charset.StandardCharsets.UTF_8).contains("ArchitecturyIntegration"),"Upstream8.0.8 removes obsolete Architectury manifest entry");
        try(var contents=JarContents.ofPath(kube)){
            check(contents.containsFile("dev/latvian/mods/kubejs/integration/architectury/ArchitecturyIntegration.class"),"Upstream8.0.8 contains real Architectury integration");
            IModFile file=(IModFile)Proxy.newProxyInstance(UpdatedResourcesTest.class.getClassLoader(),new Class[]{IModFile.class},(p,m,a)->{
                if(m.getName().equals("getContents"))return contents;
                throw new AssertionError("Native class presence must bypass historical repair before "+m.getName());
            });
            check(PluginManifestRepair.repair(manifest,"kubejs",file,UpdatedResourcesTest.class.getClassLoader())==manifest,"Actual native8.0.8 manifest remains byte-identical through historical repair");
        }
        byte[] atlas=read(nautec,"assets/minecraft/atlases/blocks.json");String text=new String(atlas,java.nio.charset.StandardCharsets.UTF_8);
        var original=JsonParser.parseString(text);var before=original.deepCopy();
        var adjusted=AtlasScopeTemplate.adjust(original,"mod/nautec","minecraft:blocks");
        check(original.equals(before),"Nautec atlas adapter preserves caller's original JSON");
        check(adjusted!=original,"Nautec2.0.22 matches existing normalized exact atlas guard");
        var expected=before.deepCopy();int changed=0;
        for(var e:expected.getAsJsonObject().getAsJsonArray("sources")){
            var o=e.getAsJsonObject();if(o.has("source")&&o.get("source").getAsString().equals("entity")){
                o.addProperty("type","neoforge:namespaced_directory");o.addProperty("namespace","nautec");changed++;
            }
        }
        check(changed==1&&adjusted.equals(expected),"Only Nautec entity directory is narrowed; other atlas sources preserved");
        check(AtlasScopeTemplate.adjust(original,"mod/foreign","minecraft:blocks")==original,"Foreign resource pack is unaffected");
        check(AtlasScopeTemplate.adjust(original,"mod/nautec","minecraft:items")==original,"Foreign atlas is unaffected");
        var modified=original.deepCopy();modified.getAsJsonObject().addProperty("future",true);
        check(AtlasScopeTemplate.adjust(modified,"mod/nautec","minecraft:blocks")==modified,"Changed future atlas is left unchanged");
        var adaptedReader=SessionResourceAdapter.atlas(new StringReader(text),"minecraft:blocks");var result=new StringWriter();adaptedReader.transferTo(result);
        // Raw CRLF formatting differs from the historical LF guard. The normalized
        // AtlasScope pass above remains applicable and performs the same correction.
        check(result.toString().equals(text),"Historical raw-byte atlas fallback leaves new CRLF resource unchanged");
        var report=new LinkedHashMap<String,Object>();report.put("status","PASS");report.put("checks",evidence.size());report.put("evidence",evidence);
        report.put("scope","Actual KubeJS8.0.8 plugin-loader transformation and guarded manifest bypass; actual Nautec2.0.22 atlas through both existing adapters. Upstream archives remain unchanged.");
        Files.writeString(Path.of(args[2]),new GsonBuilder().setPrettyPrinting().create().toJson(report));
        System.out.println("PASS "+evidence.size()+" updated resource/plugin checks");
    }
}
