package net.latrox.reforging.occultismsync;

import com.klikli_dev.occultism.integration.jei.impl.recipes.BattlefieldRecipeJEI;
import io.netty.buffer.Unpooled;
import java.security.MessageDigest;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.neoforged.neoforge.network.connection.ConnectionType;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** Loaded only on the physical client; runs on the ordered network MAIN thread. */
public final class BattlefieldSyncClient {
 private static final SnapshotAssembly<BattlefieldRecipeJEI> ASSEMBLY=new SnapshotAssembly<>();
 private static MessageDigest sha;
 private BattlefieldSyncClient(){}
 static void install(){NeoForge.EVENT_BUS.addListener(BattlefieldSyncClient::logout);}
 static void receive(BattlefieldSync.SnapshotPacket packet,IPayloadContext context){
  var client=Minecraft.getInstance();
  if(!client.isSameThread())throw new IllegalStateException("Battlefield cache sync must run on the Minecraft main thread");
  var connection=Objects.requireNonNull(client.getConnection(),"No play connection for Battlefield sync");
  if(packet.part()==0)sha=BattlefieldSync.digest();
  if(sha==null)throw new IllegalStateException("Battlefield snapshot starts without first part");
  sha.update(packet.data());
  var buffer=new RegistryFriendlyByteBuf(Unpooled.wrappedBuffer(packet.data()),connection.registryAccess(), ConnectionType.OTHER);
  var recipes=new ArrayList<BattlefieldRecipeJEI>(packet.entries());
  try{
   for(int i=0;i<packet.entries();i++)recipes.add(BattlefieldRecipeJEI.decode(buffer));
   if(buffer.isReadable())throw new IllegalStateException("Trailing Battlefield snapshot data");
  }finally{buffer.release();}
  var complete=ASSEMBLY.accept(packet.generation(),packet.part(),packet.parts(),packet.total(),recipes);
  if(complete!=null){
   BattlefieldSync.setCache(complete);
   BattlefieldSync.lastClientCount=complete.size();BattlefieldSync.lastClientParts=packet.parts();BattlefieldSync.lastClientDigest=BattlefieldSync.hex(sha.digest());sha=null;
   BattlefieldSync.LOG.info("Received {} real Battlefield recipes in {} parts before JEI recipe registration; sha256={}",BattlefieldSync.lastClientCount,packet.parts(),BattlefieldSync.lastClientDigest);
  }
 }
 private static void logout(ClientPlayerNetworkEvent.LoggingOut event){
  ASSEMBLY.reset();sha=null;BattlefieldSync.setCache(null);
  BattlefieldSync.lastClientCount=-1;BattlefieldSync.lastClientDigest="";BattlefieldSync.lastClientParts=0;
 }
}
