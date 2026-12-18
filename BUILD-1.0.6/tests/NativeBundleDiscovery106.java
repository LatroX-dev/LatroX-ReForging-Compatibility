import java.nio.file.*;
import java.lang.module.*;
import java.util.*;
import java.util.stream.*;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.loading.*;
import net.neoforged.fml.loading.moddiscovery.*;
import net.neoforged.fml.startup.StartupArgs;
import net.neoforged.neoforgespi.*;
import net.neoforged.neoforgespi.locating.*;
import net.neoforged.neoforgespi.transformation.*;
import net.neoforged.fml.classloading.transformation.ClassProcessorSet;
import com.google.gson.*;

public final class NativeBundleDiscovery106 {
 static int checks;
 static void require(boolean ok,String name){if(!ok)throw new AssertionError(name);checks++;}
 static final class Context implements ILaunchContext {
  final Path dir;final ModuleLayer layer;final Dist dist;final Set<Path> located=new HashSet<>();
  Context(Path d,ModuleLayer l,Dist dist){dir=d;layer=l;this.dist=dist;}
  public Dist getRequiredDistribution(){return dist;}
  public Path gameDirectory(){return dir;}
  public VersionInfo getVersions(){return new VersionInfo("26.1.2.124","26.1.2","26.1.2");}
  public boolean addLocated(Path p){return located.add(p.toAbsolutePath().normalize());}
  public boolean isLocated(Path p){return located.contains(p.toAbsolutePath().normalize());}
  public <T> Stream<ServiceLoader.Provider<T>> loadServices(Class<T> type){
   return Stream.concat(ServiceLoader.load(type).stream(),ServiceLoader.load(layer,type).stream().filter(p->p.type().getName().startsWith("net.latrox.reforging.")));
  }
 }
 public static void main(String[] args)throws Exception{
  Dist side=args.length>3?Dist.valueOf(args[3]):Dist.CLIENT;
  Path artifact=Path.of(args[0]).toAbsolutePath(),root=Path.of(args[1]).toAbsolutePath();Files.createDirectories(root.resolve("mods"));
  Path candidate=root.resolve("mods").resolve(artifact.getFileName());Files.copy(artifact,candidate,StandardCopyOption.REPLACE_EXISTING);
  FMLPaths.loadAbsolutePaths(root);
  StartupArgs startup=new StartupArgs(root,true,side,false,new String[0],Set.of(),List.of(),NativeBundleDiscovery106.class.getClassLoader());
  var earlyMethod=Class.forName("net.neoforged.fml.loading.EarlyServiceDiscovery").getDeclaredMethod("findEarlyServiceJars",StartupArgs.class,Path.class);earlyMethod.setAccessible(true);
  @SuppressWarnings("unchecked") List<ModFile> early=(List<ModFile>)earlyMethod.invoke(null,startup,root.resolve("mods"));
  require(early.size()==1,"one native early service file");
  require(early.getFirst().getType()==IModFile.Type.LIBRARY,"early file is native LIBRARY");
  ModuleFinder finder=ModuleFinder.of(candidate);var names=finder.findAll().stream().map(x->x.descriptor().name()).collect(Collectors.toSet());
  var cfg=ModuleLayer.boot().configuration().resolve(finder,ModuleFinder.of(),names);
  var layer=ModuleLayer.boot().defineModulesWithOneLoader(cfg,NativeBundleDiscovery106.class.getClassLoader());
  var providers=ServiceLoader.load(layer,ClassProcessorProvider.class).stream().filter(p->p.type().getName().startsWith("net.latrox.reforging.")).map(ServiceLoader.Provider::get).toList();
  require(providers.size()==24,"all twenty-four early providers");
  var processors=new ArrayList<ClassProcessor>();for(var p:providers)p.createProcessors(new ClassProcessorProvider.Context(),processors::add);
  System.out.println("Processors "+processors.stream().map(x->x.name().toString()).toList());
  require(processors.size()==25,"all twenty-five native processors: "+processors.size());
  ClassProcessorSet.builder().addProcessorProviders(providers).build();checks++;
  var readers=ServiceLoader.load(layer,IModFileReader.class).stream().filter(p->p.type().getName().startsWith("net.latrox.reforging.")).map(ServiceLoader.Provider::get).toList();
  require(readers.size()==1,"Bakeries metadata reader discovered before mods");
  Context context=new Context(root,layer,side);context.addLocated(candidate);
  // Same dependency source path used by FMLLoader for already-loaded early service libraries.
  ModDiscoverer.Result discovery=new ModDiscoverer(context).discoverMods(early);
  require(discovery.discoveryIssues().isEmpty(),"actual FML discovery has no issues: "+discovery.discoveryIssues());
  require(discovery.modFiles().size()==1,"one nested runtime file");
  ModFile runtime=discovery.modFiles().getFirst();require(runtime.getType()==IModFile.Type.MOD,"native nested MOD");
  require(runtime.getModInfos().size()==13,"all thirteen original runtime mod IDs");
  require(runtime.getMixinConfigs().size()==5,"all five mixin configurations");
  int exactPins=0;
  for(var info:runtime.getModInfos())for(var dependency:info.getDependencies()){
   String id=dependency.getModId();
   if(info.getModId().equals("reforging_bgextra_compat")&&id.equals("buildinggadgets2")){
    var range=dependency.getVersionRange();
    for(String v:List.of("26.1.2.1","26.1.2.3"))require(range.containsVersion(new org.apache.maven.artifact.versioning.DefaultArtifactVersion(v)),"BG accepted "+v);
    for(String v:List.of("26.1.2.0","26.1.2.2","26.1.2.4"))require(!range.containsVersion(new org.apache.maven.artifact.versioning.DefaultArtifactVersion(v)),"BG rejected unreviewed "+v);
    exactPins++;
   }
   if((info.getModId().equals("reforging_occultism_sync")||info.getModId().equals("reforging_viewer_runtime"))&&id.equals("jei")){
    var range=dependency.getVersionRange();
    for(String v:List.of("29.53.0.112","29.53.0.113","29.53.0.114","29.53.0.115","29.53.1"))require(range.containsVersion(new org.apache.maven.artifact.versioning.DefaultArtifactVersion(v)),"JEI accepted "+v);
    for(String v:List.of("29.53.0.111","29.54","30.0"))require(!range.containsVersion(new org.apache.maven.artifact.versioning.DefaultArtifactVersion(v)),"JEI rejects outside guarded patch line "+v);
    exactPins++;
   }
   if(info.getModId().equals("reforging_viewer_runtime")&&id.equals("emi")){
    var range=dependency.getVersionRange();
    for(String v:List.of("1.1.24","1.1.24+26.1.2+neoforge","1.1.25","1.1.99"))require(range.containsVersion(new org.apache.maven.artifact.versioning.DefaultArtifactVersion(v)),"SEMI guarded maintenance range accepts "+v);
    for(String v:List.of("1.1.23","1.2","2.0"))require(!range.containsVersion(new org.apache.maven.artifact.versioning.DefaultArtifactVersion(v)),"SEMI outside maintenance range rejected "+v);
   }
   if(id.equals("quality_food") && Set.of("reforging_bakeries_compat","reforging_qualityfood_compat","reforging_selling_quality").contains(info.getModId())){
    var range=dependency.getVersionRange();
    for(String v:List.of("2.4.5","2.4.7"))require(range.containsVersion(new org.apache.maven.artifact.versioning.DefaultArtifactVersion(v)),"QF accepted "+v);
    for(String v:List.of("2.4.4","2.4.6","2.4.8"))require(!range.containsVersion(new org.apache.maven.artifact.versioning.DefaultArtifactVersion(v)),"QF rejected unreviewed "+v);
    exactPins++;
   }
  }
  require(exactPins==6,"all six selected union or bounded ranges parsed through native ModDiscoverer");

  Map<String,String> installed=new HashMap<>();
  for(String row:Files.readAllLines(Path.of(args[4]))){String[] parts=row.split("\\t",2);installed.put(parts[0],parts[1]);}
  var dependencyEvidence=new ArrayList<Map<String,String>>();
  int currentChecks=0;
  for(var info:runtime.getModInfos())for(var dependency:info.getDependencies()){
   String id=dependency.getModId(), version=installed.get(id);
   require(version!=null,"Current original dependency present: "+info.getModId()+" -> "+id);
   require(dependency.getVersionRange().containsVersion(new org.apache.maven.artifact.versioning.DefaultArtifactVersion(version)),"Current dependency range: "+info.getModId()+" -> "+id+" "+version+" in "+dependency.getVersionRange());
   dependencyEvidence.add(Map.of("owner",info.getModId(),"dependency",id,"version",version,"range",dependency.getVersionRange().toString(),"result","PASS"));currentChecks++;
   if(id.equals("jeresources")){
    require(dependency.getVersionRange().toString().equals("[1.10.1.56,1.11)"),"Bounded JER range retained");
    for(String v:List.of("1.10.1.56","1.10.1.59","1.10.1.60","1.10.2","1.10.99"))require(dependency.getVersionRange().containsVersion(new org.apache.maven.artifact.versioning.DefaultArtifactVersion(v)),"JER maintenance range accepts "+v);
    for(String v:List.of("1.9.99","1.10.1.55","1.11","2.0"))require(!dependency.getVersionRange().containsVersion(new org.apache.maven.artifact.versioning.DefaultArtifactVersion(v)),"JER outside bounded range rejected "+v);
   }
  }
  require(currentChecks==54,"All54 own current dependency ranges checked");
  for(var module:layer.modules())try{Class.forName("net.minecraft.world.item.ItemStack",false,layer.findLoader(module.getName()));throw new AssertionError("Game types leaked into early classpath");}catch(ClassNotFoundException expected){checks++;}
  Set<String> earlyPackages=layer.modules().iterator().next().getPackages();
  Set<String> runtimePackages=runtime.getModuleDescriptor().packages();
  Set<String> overlap=new HashSet<>(earlyPackages);overlap.retainAll(runtimePackages);require(overlap.isEmpty(),"no split packages");
  var result=new LinkedHashMap<String,Object>();result.put("status","PASS_NATIVE_FML_DISCOVERY_AND_ALL_CURRENT_COMPANION_DEPENDENCIES");result.put("currentDependencyChecks",currentChecks);result.put("dependencyEvidence",dependencyEvidence);result.put("checks",checks);result.put("distribution",side.toString());result.put("earlyLibraries",early.size());result.put("earlyProviders",providers.stream().map(x->x.getClass().getName()).toList());result.put("processors",processors.stream().map(x->x.name().toString()).toList());result.put("runtimeModIds",runtime.getModInfos().stream().map(x->x.getModId()).toList());result.put("mixinConfigs",runtime.getMixinConfigs().stream().map(Object::toString).toList());result.put("nativeJarInJarDiscovery",true);result.put("gameOrWindowStarted",false);result.put("scope","Actual FML early-service scan, JPMS layer, ClassProcessorSet, ModDiscoverer and JarInJarDependencyLocator; not a full game launch or compatibility acceptance.");
  Files.writeString(Path.of(args[2]),new GsonBuilder().setPrettyPrinting().create().toJson(result));
  runtime.close();for(var file:early)file.close();System.out.println("PASS "+checks+" actual FML bundle discovery checks");
 }
}
