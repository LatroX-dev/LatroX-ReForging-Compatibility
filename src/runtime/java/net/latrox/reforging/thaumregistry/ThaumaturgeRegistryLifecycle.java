package net.latrox.reforging.thaumregistry;

import com.leclowndu93150.thaumaturge.api.aspect.*;
import com.leclowndu93150.thaumaturge.content.aspect.*;
import java.io.*;
import java.lang.reflect.*;
import java.security.*;
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.resources.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.*;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.*;
import org.slf4j.LoggerFactory;

/** Restore the original index lifecycle before login, using the current server. */
@Mod("reforging_thaum_registry")
public final class ThaumaturgeRegistryLifecycle {
 public static final ResourceKey<Registry<IAspect>> ASPECT=ResourceKey.createRegistryKey(Identifier.fromNamespaceAndPath("thaumaturge","aspect"));
 public static volatile int buildCount=0,lastIndexSize=-1,lastAspectReferences=0,lastVariantCount=0;
 public static volatile long lastAspectAmount=0;
 private static Method buildAndBroadcast;
 private static Field buildRequested,indexEntries;
 // Thaumaturge 1.1.0 keeps the same server index lifecycle. Its client
 // handler now also refreshes JEI pages in singleplayer; retain that fix.
 private static final Map<String,String> HASHES=Map.of(
  "com/leclowndu93150/thaumaturge/content/aspect/AspectIndexEvents.class","50dc7589328e97710d5b890d1cf13009e83b46f3781872a281fd4b49abc3373a",
  "com/leclowndu93150/thaumaturge/content/aspect/AspectIndexHolder.class","064ae12865c2205be58feced60295e26521abf0c78b02a2b97d45f33232c7ec8",
  "com/leclowndu93150/thaumaturge/content/aspect/AspectIndexFile.class","8d5a519d1c885362e4b47c418fd95dceb77d654f203abe1ea62b1b82ad4d3478",
  "com/leclowndu93150/thaumaturge/client/network/AspectIndexClientHandler.class","cb378aba3f39decb20ba5acdf11966a30562d632a0500545dd83e4f5c13bfe1c",
  "com/leclowndu93150/thaumaturge/content/aspect/AspectIndex.class","488a260aa443eb9f1af1b7923b9d14e240d5d7c6b3ffcae2edcdc4815d660f0c");
 public ThaumaturgeRegistryLifecycle(){
  guard();
  NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST,false,ThaumaturgeRegistryLifecycle::beforeStart);
  NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST,false,ThaumaturgeRegistryLifecycle::started);
  NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST,false,ThaumaturgeRegistryLifecycle::beforeLogin);
  if(FMLEnvironment.getDist().isClient())ThaumaturgeRegistryClient.install();
 }
 private static void guard(){
  for(var entry:HASHES.entrySet())try(var input=ThaumaturgeRegistryLifecycle.class.getClassLoader().getResourceAsStream(entry.getKey())){
   if(input==null||!entry.getValue().equals(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(input.readAllBytes()))))
    throw new IllegalStateException("Re-review Thaumaturge lifecycle compatibility after upstream update: "+entry.getKey());
  }catch(IOException|NoSuchAlgorithmException e){throw new IllegalStateException(e);}
  try{
   buildAndBroadcast=AspectIndexEvents.class.getDeclaredMethod("buildAndBroadcast",MinecraftServer.class);buildAndBroadcast.setAccessible(true);
   buildRequested=AspectIndexEvents.class.getDeclaredField("buildRequested");buildRequested.setAccessible(true);
   indexEntries=AspectIndex.class.getDeclaredField("byItem");indexEntries.setAccessible(true);
  }catch(ReflectiveOperationException e){throw new IllegalStateException("Original Thaumaturge index API changed",e);}
 }
 static void discardWorldCache(){
  AspectIndexHolder.set(AspectIndex.EMPTY);
  lastIndexSize=-1;lastAspectReferences=0;lastVariantCount=0;lastAspectAmount=0;
 }
 private static void beforeStart(ServerAboutToStartEvent event){discardWorldCache();}
 private static void started(ServerStartedEvent event){
  // Registry, recipes and datapacks are loaded at ServerStarted. The original
  // listener has just scheduled this same operation for a later first tick,
  // which can occur after player login. Complete it synchronously beforehand.
  try{
   buildAndBroadcast.invoke(null,event.getServer());
   validateCurrent(event.getServer());
   buildRequested.setBoolean(null,false); // Consume only the initial scheduled build.
   buildCount++;
   LoggerFactory.getLogger("ReForging/ThaumaturgeRegistry").info("Built/loaded current-world aspect index before login: {} items, {} aspect entries, {} variants",lastIndexSize,lastAspectReferences,lastVariantCount);
  }catch(InvocationTargetException e){throw new IllegalStateException("Original current-world aspect build failed",e.getCause());}
  catch(ReflectiveOperationException e){throw new IllegalStateException(e);}
 }
 private static void beforeLogin(PlayerEvent.PlayerLoggedInEvent event){
  if(event.getEntity() instanceof ServerPlayer player)validateCurrent(player.level().getServer());
 }
 public static void validateCurrent(MinecraftServer server){
  var registry=server.registryAccess().lookupOrThrow(ASPECT);
  var current=AspectIndexHolder.getConcrete();
  try{
   @SuppressWarnings("unchecked") var map=(Map<Object,AspectIndex.ItemEntry>)indexEntries.get(current);
   int references=0,variants=0;long amount=0;
   for(var item:map.values()){
    for(var aspect:item.base().entries()){RegistryOwnerChecks.requireCurrent(aspect.aspect(),registry);references++;amount+=aspect.amount();}
    for(var variant:item.variants()){
     variants++;
     for(var aspect:variant.aspects().entries()){RegistryOwnerChecks.requireCurrent(aspect.aspect(),registry);references++;amount+=aspect.amount();}
    }
   }
   lastIndexSize=current.size();lastAspectReferences=references;lastVariantCount=variants;lastAspectAmount=amount;
  }catch(IllegalAccessException e){throw new IllegalStateException(e);}
 }
}
