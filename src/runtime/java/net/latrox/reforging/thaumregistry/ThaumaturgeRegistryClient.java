package net.latrox.reforging.thaumregistry;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.common.NeoForge;
/** The remote-client path previously had no equivalent of ServerStopped reset. */
public final class ThaumaturgeRegistryClient {
 private ThaumaturgeRegistryClient(){}
 static void install(){NeoForge.EVENT_BUS.addListener(ThaumaturgeRegistryClient::logout);}
 private static void logout(ClientPlayerNetworkEvent.LoggingOut event){ThaumaturgeRegistryLifecycle.discardWorldCache();}
}
