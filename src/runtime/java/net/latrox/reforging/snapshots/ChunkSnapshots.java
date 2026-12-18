package net.latrox.reforging.snapshots;

import it.unimi.dsi.fastutil.longs.LongSet;
import it.unimi.dsi.fastutil.longs.LongSets;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.WeakHashMap;
import net.conczin.immersive_optimization.CommonClass;
import net.conczin.immersive_optimization.NeoForgeForcedChunkLookup;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;

@Mod("reforging_chunk_snapshots")
public final class ChunkSnapshots {
    public ChunkSnapshots(IEventBus bus) {
        bus.addListener(ChunkSnapshots::setup);
    }

    private static void setup(FMLCommonSetupEvent event) {
        // Only this provider version is known to traverse mutable ticket maps on its worker.
        ModList.get().getModContainerById("immersive_optimization")
                .filter(mod -> mod.getModInfo().getVersion().toString().equals("0.3.0"))
                .ifPresent(mod -> event.enqueueWork(Bridge::install));
    }

    // Keep references to the optional mod out of the loading path when it is absent.
    static final class Bridge {
        static void install() {
            var original = CommonClass.forcedChunkLookup;
            if (original == null || original.getClass() != NeoForgeForcedChunkLookup.class) return;
            Map<MinecraftServer, TicketSnapshot<ResourceKey<Level>>> snapshots =
                    Collections.synchronizedMap(new WeakHashMap<>());
            CommonClass.forcedChunkLookup = level -> {
                var server = level.getServer();
                if (Thread.currentThread() == server.getRunningThread()) return original.getForcedChunks(level);
                var snapshot = snapshots.computeIfAbsent(server, key -> new TicketSnapshot<>(System::nanoTime));
                var all = snapshot.read(server.getRunningThread(), server, server::isRunning, () -> {
                    Map<ResourceKey<Level>, LongSet> tickets = new HashMap<>();
                    // The native provider returns detached sets with both vanilla and NeoForge tickets.
                    // Index by key so a published snapshot cannot keep a level or server alive.
                    for (var loaded : server.getAllLevels()) {
                        tickets.put(loaded.dimension(), original.getForcedChunks(loaded));
                    }
                    return tickets;
                });
                return all.getOrDefault(level.dimension(), LongSets.EMPTY_SET);
            };
            System.getLogger("ReForging/ChunkSnapshots").log(System.Logger.Level.INFO,
                    "Using server-thread ticket snapshots for Immersive Optimization");
        }
    }
}
