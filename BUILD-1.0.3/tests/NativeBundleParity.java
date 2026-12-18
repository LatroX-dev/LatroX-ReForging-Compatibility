import java.nio.file.*;
import java.lang.module.*;
import java.lang.reflect.*;
import java.util.*;
import java.util.stream.*;
import java.util.concurrent.atomic.AtomicReference;
import java.util.zip.*;
import java.io.*;
import java.security.*;
import org.objectweb.asm.*;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.*;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.loading.FMLLoader;
import net.neoforged.fml.classloading.transformation.ClassProcessorSet;
import net.neoforged.neoforgespi.transformation.*;
import com.google.gson.*;
import sun.misc.Unsafe;

public final class NativeBundleParity {
 static int checks;static void require(boolean ok,String n){if(!ok)throw new AssertionError(n);checks++;}
 static List<ClassProcessor> load(List<Path> paths)throws Exception{
  ModuleFinder f=ModuleFinder.of(paths.toArray(Path[]::new));var names=f.findAll().stream().map(x->x.descriptor().name()).collect(Collectors.toSet());
  var cfg=ModuleLayer.boot().configuration().resolve(f,ModuleFinder.of(),names);var l=ModuleLayer.boot().defineModulesWithOneLoader(cfg,NativeBundleParity.class.getClassLoader());
  var p=ServiceLoader.load(l,ClassProcessorProvider.class).stream().filter(x->x.type().getName().startsWith("net.latrox.reforging.")).map(ServiceLoader.Provider::get).toList();
  require(p.size()==19||p.size()==20,"nineteen baseline / twenty candidate providers");var set=ClassProcessorSet.builder().addProcessorProviders(p).build();
  Method sorted=ClassProcessorSet.class.getDeclaredMethod("getSortedProcessors");sorted.setAccessible(true);
  @SuppressWarnings("unchecked") var result=(List<ClassProcessor>)sorted.invoke(set);return result;
 }
 static void setupClientFixture()throws Exception{
  Field uf=Unsafe.class.getDeclaredField("theUnsafe");uf.setAccessible(true);Unsafe u=(Unsafe)uf.get(null);
  FMLLoader l=(FMLLoader)u.allocateInstance(FMLLoader.class);
  Field dist=FMLLoader.class.getDeclaredField("dist");dist.setAccessible(true);dist.set(l,Dist.CLIENT);
  Field prod=FMLLoader.class.getDeclaredField("production");prod.setAccessible(true);prod.set(l,true);
  Field current=FMLLoader.class.getDeclaredField("current");current.setAccessible(true);
  @SuppressWarnings("unchecked") AtomicReference<FMLLoader> ref=(AtomicReference<FMLLoader>)current.get(null);ref.set(l);
 }
 static final Map<String,byte[]> targets=new TreeMap<>();static final Map<String,String> origins=new TreeMap<>();
 static List<ClassProcessor> old,newer;
 static boolean selected(String name){var c=new ClassProcessor.SelectionContext(Type.getObjectType(name),false);return old.stream().anyMatch(p->p.handlesClass(c))||newer.stream().anyMatch(p->p.handlesClass(c));}
 static void scan(byte[] jar,String origin,int depth)throws Exception{
  try(ZipInputStream z=new ZipInputStream(new ByteArrayInputStream(jar))){ZipEntry e;while((e=z.getNextEntry())!=null){
   if(e.isDirectory())continue;String n=e.getName();
   if(n.endsWith(".class")&&!n.startsWith("META-INF/versions/")){
    String name=n.substring(0,n.length()-6);if(!targets.containsKey(name)&&selected(name)){targets.put(name,z.readAllBytes());origins.put(name,origin);}
   }else if(depth<3&&n.startsWith("META-INF/jarjar/")&&n.endsWith(".jar"))scan(z.readAllBytes(),origin+"!/"+n,depth+1);
  }}
 }
 static byte[] transform(List<ClassProcessor> processors,String name,byte[] original,List<String> applied)throws Exception{
  ClassNode node=new ClassNode();new ClassReader(original).accept(node,0);byte[] hash=MessageDigest.getInstance("SHA-256").digest(original);
  var selection=new ClassProcessor.SelectionContext(Type.getObjectType(name),false);
  for(var p:processors)if(p.handlesClass(selection)){
   p.processClass(new ClassProcessor.TransformationContext(Type.getObjectType(name),node,false,(kind,details)->{},()->hash));applied.add(p.name().toString());
  }
  ClassWriter writer=new ClassWriter(0);node.accept(writer);return writer.toByteArray();
 }
 public static void main(String[] args)throws Exception{
  setupClientFixture();old=load(List.of(Path.of(args[0])));newer=load(List.of(Path.of(args[1]))).stream().filter(p->!p.name().toString().contains("emi_search_reload_thread")).toList();
  require(old.stream().map(p->p.name().toString()).toList().equals(newer.stream().map(p->p.name().toString()).toList()),"native processor ordering unchanged");
  scan(Files.readAllBytes(Path.of(args[2])),Path.of(args[2]).getFileName().toString(),0);
  scan(Files.readAllBytes(Path.of(args[5])),Path.of(args[5]).getFileName().toString(),0);
  try(var files=Files.list(Path.of(args[3]))){for(Path p:files.filter(x->x.toString().endsWith(".jar")&&!x.getFileName().toString().startsWith("reforging-")).sorted().toList())scan(Files.readAllBytes(p),p.getFileName().toString(),0);}
  List<Map<String,Object>> rows=new ArrayList<>();
  for(var e:targets.entrySet()){
   List<String> a=new ArrayList<>(),b=new ArrayList<>();byte[] x=transform(old,e.getKey(),e.getValue(),a),y=transform(newer,e.getKey(),e.getValue(),b);
   require(a.equals(b),"selected processors unchanged "+e.getKey());require(Arrays.equals(x,y),"bundled transformation byte-identical "+e.getKey());
   rows.add(Map.of("class",e.getKey(),"origin",origins.get(e.getKey()),"originalSha256",HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(e.getValue())),"processors",a,"sameTransformedBytes",true));
  }
  require(targets.size()>30,"substantial actual selected targets found");
  Map<String,Object> result=new LinkedHashMap<>();result.put("status","PASS_NATIVE_PROVIDER_PARITY");result.put("checks",checks);result.put("selectedOriginalClasses",targets.size());result.put("allPreExistingTransformsIdenticalToApprovedCompanion",true);result.put("clientEnvironmentFixture",true);result.put("targets",rows);result.put("scope","Actual installed original class bytes and native provider ordering/hash checks; The new EMI search reload processor is separately tested; only the FML CLIENT context is isolated. Not full Mixin weaving or game startup.");
  Files.writeString(Path.of(args[4]),new GsonBuilder().setPrettyPrinting().create().toJson(result));System.out.println("PASS "+checks+" provider parity checks across "+targets.size()+" original classes");
 }
}
