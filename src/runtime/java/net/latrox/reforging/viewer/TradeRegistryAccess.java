package net.latrox.reforging.viewer;

import net.minecraft.client.Minecraft;
import jeresources.util.LogHelper;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;

/** Local compatibility for JER 1.10.1.56 on Minecraft 26.1.2. */
public final class TradeRegistryAccess {
    private TradeRegistryAccess() {}

    public static RegistryAccess select(RegistryAccess client, RegistryAccess integratedServer) {
        // These immutable datapack registries are server-side in vanilla 26.1.2.
        // Use the real current world's trades when an integrated server exists.
        if (complete(integratedServer)) return integratedServer;
        // A server/mod that explicitly syncs both registries is also supported.
        if (complete(client)) return client;
        return null;
    }

    private static boolean complete(RegistryAccess access) {
        return access != null
            && access.lookup(Registries.TRADE_SET).isPresent()
            && access.lookup(Registries.VILLAGER_TRADE).isPresent();
    }

    public static RegistryAccess find() {
        Minecraft minecraft = Minecraft.getInstance();
        var server = minecraft.getSingleplayerServer();
        RegistryAccess access = select(
            minecraft.level == null ? null : minecraft.level.registryAccess(),
            server == null ? null : server.registryAccess());
        if (access == null) {
            LogHelper.warn("[ReForging JER] Villager trade data is unavailable on this connection: Minecraft 26.1.2 does not sync trade_set/villager_trade registries. Other JER resource categories remain enabled.");
        }
        return access;
    }
}
