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

public final class NativeBundleDiscovery108 {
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
  StartupArgs startup=new StartupArgs(root,true,side,false,new String[0],Set.of(),List.of(),NativeBundleDiscovery108.class.getClassLoader());
  var earlyMethod=Class.forName("net.neoforged.fml.loading.EarlyServiceDiscovery").getDeclaredMethod("findEarlyServiceJars",StartupArgs.class,Path.class);earlyMethod.setAccessible(true);
  @SuppressWarnings("unchecked") List<ModFile> early=(List<ModFile>)earlyMethod.invoke(null,startup,root.resolve("mods"));
  require(early.size()==1,"one native early service file");
  require(early.getFirst().getType()==IModFile.Type.LIBRARY,"early file is native LIBRARY");
  ModuleFinder finder=ModuleFinder.of(candidate);var names=finder.findAll().stream().map(x->x.descriptor().name()).collect(Collectors.toSet());
  var cfg=ModuleLayer.boot().configuration().resolve(finder,ModuleFinder.of(),names);
  var layer=ModuleLayer.boot().defineModulesWithOneLoader(cfg,NativeBundleDiscovery108.class.getClassLoader());
  var providers=ServiceLoader.load(layer,ClassProcessorProvider.class).stream().filter(p->p.type().getName().startsWith("net.latrox.reforging.")).map(ServiceLoader.Provider::get).toList();
  var expected = JsonParser.parseString(Files.readString(Path.of(args[5]))).getAsJsonObject();
  Set<String> expectedProviders = new HashSet<>(); for (var e:expected.getAsJsonArray("providers")) expectedProviders.add(e.getAsString());
  require(providers.stream().map(p->p.getClass().getName()).collect(Collectors.toSet()).equals(expectedProviders),"Every declared early provider discovered once");
  require(providers.size()==expectedProviders.size(),"No duplicate early providers");
  var processors=new ArrayList<ClassProcessor>();for(var p:providers)p.createProcessors(new ClassProcessorProvider.Context(),processors::add);
  System.out.println("Processors "+processors.stream().map(x->x.name().toString()).toList());
  require(processors.stream().map(p->p.name().toString()).distinct().count()==processors.size(),"Unique processor identities");
  ClassProcessorSet.builder().addProcessorProviders(providers).build();checks++;
  var readers=ServiceLoader.load(layer,IModFileReader.class).stream().filter(p->p.type().getName().startsWith("net.latrox.reforging.")).map(ServiceLoader.Provider::get).toList();
  require(readers.size()==1,"Bakeries metadata reader discovered before mods");
  Context context=new Context(root,layer,side);context.addLocated(candidate);
  // Same dependency source path used by FMLLoader for already-loaded early service libraries.
  ModDiscoverer.Result discovery=new ModDiscoverer(context).discoverMods(early);
  require(discovery.discoveryIssues().isEmpty(),"actual FML discovery has no issues: "+discovery.discoveryIssues());
  require(discovery.modFiles().size()==1,"one nested runtime file");
  ModFile runtime=discovery.modFiles().getFirst();require(runtime.getType()==IModFile.Type.MOD,"native nested MOD");
  Set<String> expectedIds=new HashSet<>(); for(var e:expected.getAsJsonArray("runtimeModIds"))expectedIds.add(e.getAsString());
  require(runtime.getModInfos().stream().map(m->m.getModId()).collect(Collectors.toSet()).equals(expectedIds),"All immutable runtime mod IDs discovered");
  require(runtime.getMixinConfigs().size()==expected.get("mixinConfigCount").getAsInt(),"All immutable mixin configurations discovered");
  var farmland=processors.stream().filter(p->p.name().toString().equals("reforging:regions_farmland_trample")).toList();
  require(farmland.size()==1,"Exactly one new farmland processor on "+side);
  require(farmland.getFirst().handlesClass(new ClassProcessor.SelectionContext(org.objectweb.asm.Type.getObjectType("net/regions_unexplored/block/type/dirt/RUFarmlandBlock"),false)),"Native-discovered farmland processor selects RU on "+side);

  var self=processors.stream().filter(p->p.name().toString().equals("reforging:kubejs_itemstack_self")).toList();
  require(self.size()==1,"Exactly one ItemStack self processor on "+side);
  require(self.getFirst().handlesClass(new ClassProcessor.SelectionContext(org.objectweb.asm.Type.getObjectType("dev/latvian/mods/kubejs/core/mixin/ItemStackMixin"),false)),"Native-discovered ItemStack self processor selects the original mixin on "+side);

  Map<String,String> installed=new HashMap<>();
  for(String row:Files.readAllLines(Path.of(args[4]))){String[] parts=row.split("\\t",2);installed.put(parts[0],parts[1]);}
  var dependencyEvidence=new ArrayList<Map<String,String>>();
  int currentChecks=0;
  for(var info:runtime.getModInfos())for(var dependency:info.getDependencies()){
   String id=dependency.getModId(), version=installed.get(id);
   require(version!=null,"Current original dependency present: "+info.getModId()+" -> "+id);
   require(dependency.getVersionRange().containsVersion(new org.apache.maven.artifact.versioning.DefaultArtifactVersion(version)),"Current dependency range: "+info.getModId()+" -> "+id+" "+version+" in "+dependency.getVersionRange());
   dependencyEvidence.add(Map.of("owner",info.getModId(),"dependency",id,"version",version,"range",dependency.getVersionRange().toString(),"result","PASS"));currentChecks++;

  }
  require(currentChecks==expected.get("dependencyCount").getAsInt(),"Every declared current dependency range checked");
  var heat=processors.stream().filter(p->p.name().toString().equals("reforging:mekanism_heat_fraction")).toList();
  require(heat.size()==1,"Exactly one heat remainder processor on "+side);
  for(var target:expected.getAsJsonArray("heatTargets"))require(heat.getFirst().handlesClass(new ClassProcessor.SelectionContext(org.objectweb.asm.Type.getObjectType(target.getAsString()),false)),"Heat guard discovered for "+target+" on "+side);
  var workbench=processors.stream().filter(p->p.name().toString().equals("reforging:workbench_shift_range")).toList();
  require(workbench.size()==1,"Exactly one Workbench transfer processor on "+side);
  require(workbench.getFirst().handlesClass(new ClassProcessor.SelectionContext(org.objectweb.asm.Type.getObjectType(expected.get("workbenchTarget").getAsString()),false)),"Workbench guard discovered on "+side);
  for(var module:layer.modules())try{Class.forName("net.minecraft.world.item.ItemStack",false,layer.findLoader(module.getName()));throw new AssertionError("Game types leaked into early classpath");}catch(ClassNotFoundException absentGameClass){checks++;}
  Set<String> earlyPackages=layer.modules().iterator().next().getPackages();
  Set<String> runtimePackages=runtime.getModuleDescriptor().packages();
  Set<String> overlap=new HashSet<>(earlyPackages);overlap.retainAll(runtimePackages);require(overlap.isEmpty(),"no split packages");
  var result=new LinkedHashMap<String,Object>();result.put("status","PASS_NATIVE_FML_DISCOVERY_AND_ALL_CURRENT_COMPANION_DEPENDENCIES");result.put("currentDependencyChecks",currentChecks);result.put("dependencyEvidence",dependencyEvidence);result.put("checks",checks);result.put("distribution",side.toString());result.put("earlyLibraries",early.size());result.put("earlyProviders",providers.stream().map(x->x.getClass().getName()).toList());result.put("processors",processors.stream().map(x->x.name().toString()).toList());result.put("runtimeModIds",runtime.getModInfos().stream().map(x->x.getModId()).toList());result.put("mixinConfigs",runtime.getMixinConfigs().stream().map(Object::toString).toList());result.put("nativeJarInJarDiscovery",true);result.put("gameOrWindowStarted",false);result.put("scope","Actual FML early-service scan, JPMS layer, ClassProcessorSet, ModDiscoverer and JarInJarDependencyLocator; not a full game launch or compatibility acceptance.");
  Files.writeString(Path.of(args[2]),new GsonBuilder().setPrettyPrinting().create().toJson(result));
  runtime.close();for(var file:early)file.close();System.out.println("PASS "+checks+" actual FML bundle discovery checks");
 }
}
