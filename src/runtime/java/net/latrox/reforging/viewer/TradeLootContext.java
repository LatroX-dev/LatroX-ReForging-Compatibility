package net.latrox.reforging.viewer;

import java.util.Objects;
import java.util.function.Function;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.core.HolderGetter;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;

/** Supplies real current-world data to JER's unchanged trade sampling loop. */
public final class TradeLootContext {
    private TradeLootContext() {}

    public static ServerLevel selectLevel(ResourceKey<Level> dimension,
            Function<ResourceKey<Level>, ServerLevel> levels, Supplier<ServerLevel> overworld) {
        ServerLevel selected = dimension == null ? null : levels.apply(dimension);
        if (selected == null) selected = overworld.get();
        return Objects.requireNonNull(selected, "[ReForging JER] No real loaded server level for trade sampling");
    }

    private static MinecraftServer integratedServer() {
        return Objects.requireNonNull(Minecraft.getInstance().getSingleplayerServer(),
            "[ReForging JER] Trade loot functions require a real ServerLevel; unavailable on this remote connection");
    }

    public static ServerLevel currentLevel() {
        Minecraft minecraft = Minecraft.getInstance();
        MinecraftServer server = integratedServer();
        return selectLevel(minecraft.level == null ? null : minecraft.level.dimension(),
            server::getLevel, server::overworld);
    }

    public static HolderGetter.Provider currentLootData() {
        return integratedServer().reloadableRegistries().lookup();
    }
}
