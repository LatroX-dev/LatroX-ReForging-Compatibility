package net.latrox.reforging.lanmap;

import com.mojang.logging.LogUtils;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.EnumMap;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.network.Connection;
import org.slf4j.Logger;

/** Called only by the two automatic multiplayer-address branches in the client mods. */
public final class LanMapClientRoots {
    private static final Logger LOGGER = LogUtils.getLogger();

    /** Added only to validated Xaero classes. Loading marker types does not initialize any client integration. */
    public interface ManagedRootSupport {}

    private static final class Compatibility {
        static final boolean ready = allHooksPresent();
        private static boolean allHooksPresent() {
            String[] classes = {"xaero.map.MapProcessor", "xaero.hud.minimap.world.state.MinimapWorldStateUpdater",
                    "xaero.map.world.MapWorld", "xaero.map.world.MapDimension", "xaero.map.file.MapSaveLoad"};
            try {
                for (String name : classes) {
                    Class<?> type = Class.forName(name, false, LanMapClientRoots.class.getClassLoader());
                    if (!ManagedRootSupport.class.isAssignableFrom(type)) return false;
                }
                return true;
            } catch (ClassNotFoundException | LinkageError unavailable) {
                return false;
            }
        }
    }

    private enum Layer {
        MAP(5), WAYPOINTS(4);
        final int currentFormat;
        Layer(int currentFormat) { this.currentFormat = currentFormat; }
    }

    private record Choice(String nativeName, LanMapRoots.Selection roots) {}
    private static final class Session {
        final LanMapIdentity.Identity identity;
        final EnumMap<Layer, Choice> choices = new EnumMap<>(Layer.class);
        Session(LanMapIdentity.Identity identity) { this.identity = identity; }
    }
    private static final Map<Connection, Session> sessions = new WeakHashMap<>();

    private LanMapClientRoots() {}

    public static String mapRoot(String nativeRoot, ClientPacketListener listener, int format, boolean addressEnabled) {
        return root(Layer.MAP, nativeRoot, listener, format, addressEnabled);
    }

    public static String waypointRoot(String nativeRoot, ClientPacketListener listener, int format, boolean addressEnabled) {
        return root(Layer.WAYPOINTS, nativeRoot, listener, format, addressEnabled);
    }

    private static String root(Layer layer, String nativeRoot, ClientPacketListener listener, int format,
                               boolean addressEnabled) {
        ServerData server = listener.getServerData();
        if (!addressEnabled || server == null || server.isRealm()) return nativeRoot;
        Connection connection = listener.getConnection();
        LanMapIdentity.Identity identity = LanMapIdentity.get(connection);
        if (identity == null || connection.isMemoryConnection()
                || !(connection.getRemoteAddress() instanceof InetSocketAddress peer)
                || !validRemotePeer(peer.getAddress()) || !Compatibility.ready)
            return nativeRoot;
        return select(layer, nativeRoot, format, connection, identity);
    }

    /**
     * Validates that the remote socket address is a usable unicast peer.
     * Because LanMapIdentity is sent exclusively by a published integrated server
     * (!isDedicatedServer() && isPublished()), LAN guests connecting via Direct Connect,
     * mcwifipnp UPnP/public IP, DDNS, Tailscale/CGNAT, Hamachi, ZeroTier or IPv6 are all accepted.
     */
    static boolean validRemotePeer(InetAddress address) {
        if (address == null || address.isAnyLocalAddress() || address.isMulticastAddress()) return false;
        byte[] bytes = address.getAddress();
        if (bytes.length == 4 && (bytes[0] & 0xff) >= 240) return false; // Reserved and limited broadcast.
        return true;
    }

    private static synchronized String select(Layer layer, String nativeRoot, int format,
                                               Connection connection, LanMapIdentity.Identity identity) {
        Session session = sessions.get(connection);
        if (session == null || !session.identity.equals(identity)) {
            session = new Session(identity);
            sessions.put(connection, session);
        }
        Choice choice = session.choices.get(layer);
        if (format == layer.currentFormat && (choice == null || !choice.nativeName.equals(nativeRoot))) {
            // Both mods normally use the same name. Older formats and some hostnames have different escaping.
            Choice other = session.choices.get(layer == Layer.MAP ? Layer.WAYPOINTS : Layer.MAP);
            if (other != null && other.nativeName.equals(nativeRoot)) {
                choice = other;
            } else {
                LanMapRoots.Selection resolved = LanMapRoots.resolve(
                        Minecraft.getInstance().gameDirectory.toPath().resolve("xaero"),
                        identity.worldId(), identity.xaeroId(), nativeRoot);
                choice = new Choice(nativeRoot, resolved);
                LOGGER.info("[ReForging LAN] Resolved Xaero roots for worldId={} native={} -> map={} (managed={}), waypoints={} (managed={})",
                        identity.worldId(), nativeRoot,
                        resolved.mapRoot(), resolved.mapManaged(),
                        resolved.waypointRoot(), resolved.waypointManaged());
            }
            session.choices.put(layer, choice);
        }
        if (choice == null) return nativeRoot;
        // On init, both mods request the current format first. They then try to move obsolete address
        // directories into the current path. Returning the selected root for all managed format variants
        // makes that native migration a no-op, including when this world's directory is still empty.
        LanMapRoots.Selection roots = choice.roots;
        if (layer == Layer.MAP) {
            if (!roots.mapManaged()) return nativeRoot;
            // Format 0 is passed to MapWorld as the obsolete flat-layout ID. Null disables its two
            // conditional file moves via the guarded native getOldFolder and its two patched consumers.
            return format == 0 ? null : roots.mapRoot();
        }
        return roots.waypointManaged() ? roots.waypointRoot() : nativeRoot;
    }
}
