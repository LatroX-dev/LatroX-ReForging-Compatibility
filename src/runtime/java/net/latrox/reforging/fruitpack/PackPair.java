package net.latrox.reforging.fruitpack;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.Set;
import java.util.function.Function;
import net.minecraft.server.packs.PackType;

/** Only an unambiguous client and server pair can replace the unfiltered registration. */
public final class PackPair {
    private PackPair() {}

    public static <T> Iterator<T> select(Set<T> entries, PackType requested, Function<T, PackType> identify) {
        T client = null, server = null;
        for (T entry : entries) {
            PackType kind = identify.apply(entry);
            if (kind == PackType.CLIENT_RESOURCES) {
                if (client != null) return entries.iterator();
                client = entry;
            } else if (kind == PackType.SERVER_DATA) {
                if (server != null) return entries.iterator();
                server = entry;
            }
        }
        if (client == null || server == null || requested == null) return entries.iterator();
        T other = requested == PackType.CLIENT_RESOURCES ? server : client;
        var ordered = new ArrayList<T>(entries.size() - 1);
        for (T entry : entries) if (entry != other) ordered.add(entry);
        return ordered.iterator();
    }
}
