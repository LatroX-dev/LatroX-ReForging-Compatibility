package net.latrox.reforging.lanmap;

import com.mojang.logging.LogUtils;
import io.netty.buffer.ByteBuf;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.function.Consumer;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.Connection;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.configuration.ServerConfigurationPacketListener;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ConfigurationTask;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.network.event.RegisterClientPayloadHandlersEvent;
import net.neoforged.neoforge.network.configuration.ICustomConfigurationTask;
import net.neoforged.neoforge.network.event.RegisterConfigurationTasksEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.HandlerThread;
import net.neoforged.neoforge.server.ServerLifecycleHooks;
import org.slf4j.Logger;
import xaero.map.server.MinecraftServerData;
import xaero.map.server.level.LevelMapProperties;

/** Identifies the host save before either client map opens a storage root. */
@EventBusSubscriber(modid = "reforging_viewer_runtime")
public final class LanMapIdentity {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Identifier ID = Identifier.fromNamespaceAndPath("reforging", "lan_map_identity");
    private static final Map<Connection, Identity> RECEIVED = Collections.synchronizedMap(new WeakHashMap<>());

    private LanMapIdentity() {}

    public record Identity(UUID worldId, int xaeroId) implements CustomPacketPayload {
        static final Type<Identity> TYPE = new Type<>(ID);
        static final StreamCodec<ByteBuf, Identity> CODEC = StreamCodec.composite(
                UUIDUtil.STREAM_CODEC, Identity::worldId, ByteBufCodecs.INT, Identity::xaeroId, Identity::new);

        @Override public Type<Identity> type() { return TYPE; }
    }

    public static Identity get(Connection connection) {
        return RECEIVED.get(connection);
    }

    @SubscribeEvent
    public static void registerPayload(RegisterPayloadHandlersEvent event) {
        event.registrar("1").optional().configurationToClient(Identity.TYPE, Identity.CODEC);
    }

    @EventBusSubscriber(modid = "reforging_viewer_runtime", value = Dist.CLIENT)
    public static final class ClientHandler {
        @SubscribeEvent
        public static void register(RegisterClientPayloadHandlersEvent event) {
            // Record it synchronously on this connection before later configuration/play packets.
            event.register(Identity.TYPE, HandlerThread.NETWORK, (payload, context) -> {
                RECEIVED.put(context.connection(), payload);
                LOGGER.info("[ReForging LAN] Received host map identity worldId={} xaeroId={}",
                        payload.worldId(), payload.xaeroId());
            });
        }
    }

    @SubscribeEvent
    public static void configureGuest(RegisterConfigurationTasksEvent event) {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        ServerConfigurationPacketListener guest = event.getListener();
        if (server != null && !server.isDedicatedServer() && server.isPublished()
                && !guest.getConnection().isMemoryConnection() && guest.hasChannel(Identity.TYPE)
                && ModList.get().isLoaded("xaeroworldmap")) {
            event.register(new SendIdentity(server, guest));
        }
    }

    private record SendIdentity(MinecraftServer server, ServerConfigurationPacketListener guest)
            implements ICustomConfigurationTask {
        private static final ConfigurationTask.Type TYPE = new ConfigurationTask.Type(ID);

        @Override public ConfigurationTask.Type type() { return TYPE; }

        @Override
        public void run(Consumer<CustomPacketPayload> sender) {
            // Xaero's cache and vanilla SavedData belong to the integrated server thread.
            server.execute(() -> {
                if (!guest.getConnection().isConnected()) return;
                try {
                    Identity identity = HostSave.read(server);
                    if (identity != null) {
                        sender.accept(identity);
                        LOGGER.info("[ReForging LAN] Sent host map identity worldId={} xaeroId={} to remote guest",
                                identity.worldId(), identity.xaeroId());
                    } else {
                        LOGGER.warn("[ReForging LAN] Host save identity unavailable; guest will use native Xaero root");
                    }
                } catch (IOException | RuntimeException | LinkageError ex) {
                    LOGGER.warn("Could not identify this LAN save for Xaero. Using the normal address selection.", ex);
                } finally {
                    if (guest.getConnection().isConnected()) guest.finishCurrentTask(TYPE);
                }
            });
        }
    }

    private static final class HostSave extends SavedData {
        private static final SavedDataType<HostSave> DATA = new SavedDataType<>(ID,
                () -> new HostSave(UUID.randomUUID()),
                UUIDUtil.CODEC.fieldOf("world_id").codec().xmap(HostSave::new, saved -> saved.worldId));
        private final UUID worldId;

        private HostSave(UUID worldId) { this.worldId = worldId; }

        static Identity read(MinecraftServer server) throws IOException {
            Path propertiesFile = server.getWorldPath(LevelResource.LEVEL_DATA_FILE).getParent().resolve("xaeromap.txt");
            if (!Files.notExists(propertiesFile, LinkOption.NOFOLLOW_LINKS)
                    && !Files.isRegularFile(propertiesFile, LinkOption.NOFOLLOW_LINKS)) return null;
            // Use Xaero's own load/create/cache path, including the very first LAN join.
            LevelMapProperties properties = MinecraftServerData.get(server).getLevelProperties(propertiesFile);
            if (!properties.isUsable() || !persistedIdMatches(propertiesFile, properties.getId())) return null;
            var storage = server.getDataStorage();
            Path uuidFile = ID.withSuffix(".dat").resolveAgainst(server.getWorldPath(LevelResource.DATA));
            boolean absent = Files.notExists(uuidFile, LinkOption.NOFOLLOW_LINKS);
            if (!absent && !Files.isRegularFile(uuidFile, LinkOption.NOFOLLOW_LINKS)) return null;
            HostSave saved = storage.get(DATA);
            if (saved == null) {
                // A read/codec error also returns null. Preserve an existing ID for recovery.
                if (!absent) return null;
                saved = storage.computeIfAbsent(DATA);
            }
            return new Identity(saved.worldId, properties.getId());
        }

        private static boolean persistedIdMatches(Path file, int id) throws IOException {
            // Xaero may report a usable random in-memory ID when its input was malformed.
            try (InputStream input = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
                byte[] bytes = input.readNBytes(4097);
                if (bytes.length > 4096) return false;
                return new String(bytes, StandardCharsets.UTF_8).lines().filter(line -> line.startsWith("id:"))
                        .toList().equals(java.util.List.of("id:" + id));
            }
        }
    }
}
