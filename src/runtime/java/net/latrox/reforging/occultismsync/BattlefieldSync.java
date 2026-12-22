package net.latrox.reforging.occultismsync;

import com.klikli_dev.occultism.integration.jei.impl.recipes.BattlefieldRecipeJEI;
import io.netty.buffer.Unpooled;
import java.io.*;
import java.lang.reflect.Field;
import java.security.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.neoforged.neoforge.network.connection.ConnectionType;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.neoforged.bus.api.*;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.OnDatapackSyncEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.HandlerThread;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Missing server-owned Battlefield recipe transport; leaves all upstream JARs intact. */
@Mod("reforging_occultism_sync")
public final class BattlefieldSync {
 public static final Logger LOG=LoggerFactory.getLogger("ReForging/OccultismSync");
 public static volatile int lastServerCount=-1,lastClientCount=-1,lastClientParts=0;
 public static volatile String lastServerDigest="",lastClientDigest="";
 private static final AtomicLong GENERATION=new AtomicLong();
 private static final Map<String,String> SOURCE_HASHES=Map.of(
  "com/klikli_dev/occultism/integration/jei/impl/JeiPlugin.class","4432759f73e25537c420429c5438b9239beb60378d577d1c6105cafd54a0ecda",
  "com/klikli_dev/occultism/integration/jei/impl/JeiPlugin$ClientRecipeSync.class","402c6428eb13afe14eace534350f47c649ad72c152ac4582924e0b0a5021d84f",
  "com/klikli_dev/occultism/integration/jei/impl/JeiPlugin$ServerRecipeSync.class","32fe7582cfa7dc9727a558fef93633960e8556ff9932d20cbd1154e341a5701c",
  "com/klikli_dev/occultism/integration/jei/impl/recipes/BattlefieldRecipeJEI.class","f234f173099b5bb65e7e80a60757175961ba05c877b66e2bac176cbe7829d95b");
 private static final Map<String,String> NATIVE_SYNC_HASHES=Map.of(
  "com/klikli_dev/occultism/integration/jei/impl/JeiPlugin.class","846b2f15f72aaddce9f01e6793e8d6ed60d0876ac4678889031a03630cf86d12",
  "com/klikli_dev/occultism/integration/jei/impl/JeiPlugin$ClientRecipeSync.class","c1666fd4fa05e6a5c149a8325ff1968445c68796515a52911397a57857cd9d77",
  "com/klikli_dev/occultism/integration/jei/impl/JeiPlugin$ServerRecipeSync.class","9c22241babfef8bb941edd792becffc673c99e9c39a1024c4903d89c25b7629b",
  "com/klikli_dev/occultism/integration/jei/impl/recipes/BattlefieldRecipeJEI.class","d2bbc3245494705f491a6c960c31b33d90441a6115c3e08cfd2b2eba2da1b409",
  "com/klikli_dev/occultism/network/Networking.class","472ec724bc4b53c1d6188ad4905444908cdb1b56aacb0900c472de5b7f3747b9",
  "com/klikli_dev/occultism/network/messages/MessageSyncBattlefieldRecipes.class","c4b1869c213c5bc7a750e6c843277aa5202718819caa06445a94eca6e17f68cd");
 // Occultism 1.266.2 native Battlefield sync (skips cache rebuild on per-player join & avoids exploration-map loot stalls).
 private static final Map<String,String> NATIVE_SYNC_HASHES_12662=Map.of(
  "com/klikli_dev/occultism/integration/jei/impl/JeiPlugin.class","86eca6471635bb3eede0d7cc74b85144eb411ca6fbfae1671fcf7fef2aeb857c",
  "com/klikli_dev/occultism/integration/jei/impl/JeiPlugin$ClientRecipeSync.class","85ffaaed3ad88fb3a188c3c1969762d43f777eeba09e0f9135ef8b9a0172fdcc",
  "com/klikli_dev/occultism/integration/jei/impl/JeiPlugin$ServerRecipeSync.class","ecf860fa85a8102e2d5c2e063f0af0a4f14a00075a79070acd251df50fa634a5",
  "com/klikli_dev/occultism/integration/jei/impl/recipes/BattlefieldRecipeJEI.class","0b2ae747f5538a68eeebd7f1d7926aca6c4e7ab5e55e5944d59145ad9f7954b9",
  "com/klikli_dev/occultism/network/Networking.class","472ec724bc4b53c1d6188ad4905444908cdb1b56aacb0900c472de5b7f3747b9",
  "com/klikli_dev/occultism/network/messages/MessageSyncBattlefieldRecipes.class","c4b1869c213c5bc7a750e6c843277aa5202718819caa06445a94eca6e17f68cd");
 public static volatile boolean usesNativeTransport;
 private static Field cache;
 public BattlefieldSync(IEventBus modBus){
  // Occultism 1.260.4 now owns this transport and has a separate client cache.
  // Do not register our legacy payload/listeners on that independently reviewed code.
  if(matchesSources(NATIVE_SYNC_HASHES)||matchesSources(NATIVE_SYNC_HASHES_12662)){
   usesNativeTransport=true;
   LOG.info("Using reviewed native Occultism Battlefield recipe synchronization");
   return;
  }
  verifySources();
  modBus.addListener(BattlefieldSync::registerPayloads);
  NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST,false,BattlefieldSync::onSync);
  if(FMLEnvironment.getDist().isClient())BattlefieldSyncClient.install();
 }
 public static MessageDigest digest(){try{return MessageDigest.getInstance("SHA-256");}catch(NoSuchAlgorithmException e){throw new AssertionError(e);}}
 public static String hex(byte[] bytes){return HexFormat.of().formatHex(bytes);}
 private static boolean matchesSources(Map<String,String> expectedSources){
  for(var expected:expectedSources.entrySet()){
   try(var stream=BattlefieldSync.class.getClassLoader().getResourceAsStream(expected.getKey())){
    if(stream==null||!expected.getValue().equals(hex(digest().digest(stream.readAllBytes()))))return false;
   }catch(IOException e){throw new UncheckedIOException(e);}
  }
  return true;
 }
 private static void verifySources(){
  for(var expected:SOURCE_HASHES.entrySet()){
   try(var stream=BattlefieldSync.class.getClassLoader().getResourceAsStream(expected.getKey())){
    if(stream==null||!expected.getValue().equals(hex(digest().digest(stream.readAllBytes()))))
     throw new IllegalStateException("Re-review Occultism Battlefield compatibility for changed upstream class: "+expected.getKey());
   }catch(IOException e){throw new UncheckedIOException(e);}
  }
  try{cache=BattlefieldRecipeJEI.class.getDeclaredField("cachedRecipes");cache.setAccessible(true);}
  catch(ReflectiveOperationException e){throw new IllegalStateException("Original Battlefield cache field changed",e);}
 }
 static void setCache(List<BattlefieldRecipeJEI> values){
  try{cache.set(null,values);}catch(IllegalAccessException e){throw new IllegalStateException(e);}
 }
 private static void registerPayloads(RegisterPayloadHandlersEvent event){
  event.registrar("1").executesOn(HandlerThread.MAIN).playToClient(SnapshotPacket.TYPE,SnapshotPacket.CODEC,
   (packet,context)->BattlefieldSyncClient.receive(packet,context));
 }
 private static void onSync(OnDatapackSyncEvent event){
  // Original NORMAL listener already rebuilt this from real server loot/tags/config.
  var recipes=Objects.requireNonNull(BattlefieldRecipeJEI.getCachedRecipes(),"Occultism server Battlefield cache was not generated before LOWEST sync");
  if(recipes.size()>SnapshotAssembly.MAX_ROWS)throw new IllegalStateException("Too many Battlefield recipes for bounded sync: "+recipes.size());
  var access=event.getPlayerList().getServer().registryAccess();
  var chunks=new ArrayList<byte[]>();var counts=new ArrayList<Integer>();
  var bytes=new ByteArrayOutputStream();int count=0;var sha=digest();
  for(var recipe:recipes){
   var encoded=new RegistryFriendlyByteBuf(Unpooled.buffer(),access, ConnectionType.OTHER);
   byte[] row;
   try{BattlefieldRecipeJEI.encode(recipe,encoded);row=new byte[encoded.readableBytes()];encoded.readBytes(row);}
   finally{encoded.release();}
   if(row.length>SnapshotAssembly.MAX_PART_BYTES)throw new IllegalStateException("Single Battlefield recipe exceeds bounded payload size");
   if(count>0&&(count==SnapshotAssembly.MAX_PART_ROWS||bytes.size()+row.length>SnapshotAssembly.MAX_PART_BYTES)){
    chunks.add(bytes.toByteArray());counts.add(count);bytes.reset();count=0;
   }
   bytes.writeBytes(row);sha.update(row);count++;
  }
  if(count>0||chunks.isEmpty()){chunks.add(bytes.toByteArray());counts.add(count);}
  if(chunks.size()>SnapshotAssembly.MAX_PARTS)throw new IllegalStateException("Too many Battlefield snapshot parts");
  long generation=GENERATION.incrementAndGet();
  // OnDatapackSyncEvent only collects recipe types. CommonHooks sends the recipe
  // packet after this event returns, so these ordered MAIN-thread packets arrive first.
  var players=event.getRelevantPlayers().toList();
  for(int i=0;i<chunks.size();i++){
   var packet=new SnapshotPacket(generation,i,chunks.size(),recipes.size(),counts.get(i),chunks.get(i));
   for(var player:players)PacketDistributor.sendToPlayer(player,packet);
  }
  lastServerCount=recipes.size();lastServerDigest=hex(sha.digest());
  LOG.info("Sent {} server-generated Battlefield recipes in {} parts to {} player(s); sha256={}",lastServerCount,chunks.size(),players.size(),lastServerDigest);
 }
 public record SnapshotPacket(long generation,int part,int parts,int total,int entries,byte[] data) implements CustomPacketPayload {
  public static final Type<SnapshotPacket> TYPE=new Type<>(Identifier.fromNamespaceAndPath("reforging_occultism_sync","battlefield"));
  public static final StreamCodec<RegistryFriendlyByteBuf,SnapshotPacket> CODEC=CustomPacketPayload.codec(SnapshotPacket::write,SnapshotPacket::read);
  public SnapshotPacket{SnapshotAssembly.validate(part,parts,total,entries,data.length);data=data.clone();}
  private void write(RegistryFriendlyByteBuf buffer){buffer.writeLong(generation);buffer.writeVarInt(part);buffer.writeVarInt(parts);buffer.writeVarInt(total);buffer.writeVarInt(entries);buffer.writeByteArray(data);}
  private static SnapshotPacket read(RegistryFriendlyByteBuf buffer){return new SnapshotPacket(buffer.readLong(),buffer.readVarInt(),buffer.readVarInt(),buffer.readVarInt(),buffer.readVarInt(),buffer.readByteArray(SnapshotAssembly.MAX_PART_BYTES));}
  public Type<SnapshotPacket> type(){return TYPE;}
 }
}
