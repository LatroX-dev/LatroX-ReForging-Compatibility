package net.latrox.reforging.zipindex;

import java.util.*;
import java.util.zip.*;

/** Method bodies are copied into vanilla FilePackResources; no runtime linkage to this class. */
public final class CacheDonor {
    private static Map<ZipFile,Map<String,List<ZipEntry>>> reforging$zipEntries;
    private static Map<ZipFile,NavigableMap<String,List<ZipEntry>>> reforging$zipNames;
    private static Map<ZipFile,IdentityHashMap<ZipEntry,Integer>> reforging$zipOrder;

    public static synchronized Enumeration<? extends ZipEntry> reforging$entries(ZipFile zip, String prefix) {
        // Preserve the closed-ZipFile exception. Values never retain their weak key.
        zip.size();
        if (reforging$zipEntries == null) {
            reforging$zipEntries = new WeakHashMap<>();
            reforging$zipNames = new WeakHashMap<>();
            reforging$zipOrder = new WeakHashMap<>();
        }
        Map<String,List<ZipEntry>> queries = reforging$zipEntries.get(zip);
        if (queries == null) {
            queries = new HashMap<>();
            NavigableMap<String,List<ZipEntry>> names = new TreeMap<>();
            IdentityHashMap<ZipEntry,Integer> order = new IdentityHashMap<>();
            Enumeration<? extends ZipEntry> entries = zip.entries();
            int ordinal=0;
            while (entries.hasMoreElements()) {
                ZipEntry entry=entries.nextElement();order.put(entry,ordinal++);
                List<ZipEntry> sameName=names.get(entry.getName());
                if(sameName==null){sameName=new ArrayList<>();names.put(entry.getName(),sameName);}
                sameName.add(entry);
            }
            reforging$zipNames.put(zip,names);reforging$zipOrder.put(zip,order);
            reforging$zipEntries.put(zip,queries);
        }
        List<ZipEntry> found = queries.get(prefix);
        if (found == null) {
            TreeMap<Integer,ZipEntry> originalOrder = new TreeMap<>();
            IdentityHashMap<ZipEntry,Integer> ordinals=reforging$zipOrder.get(zip);
            // Seek straight to the prefix; no full-archive rescan for every tag/datamap.
            for(Map.Entry<String,List<ZipEntry>> bucket:reforging$zipNames.get(zip).tailMap(prefix,true).entrySet()) {
                if(!bucket.getKey().startsWith(prefix))break;
                for(ZipEntry entry:bucket.getValue())originalOrder.put(ordinals.get(entry),entry);
            }
            found = List.copyOf(originalOrder.values());
            queries.put(prefix,found);
        }
        // Exact archive iteration order, duplicate entries and original ZipEntry objects.
        return Collections.enumeration(found);
    }
}
