package net.latrox.reforging.lanmap;

import java.io.IOException;
import java.io.InputStream;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryIteratorException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.zip.ZipInputStream;

/** Reads Xaero stores and records association ownership separately. Names include Multiplayer_. */
public final class LanMapRoots {
    private static final String PREFIX = "Multiplayer_";
    private static final String STABLE_PREFIX = PREFIX + "ReForging-LAN-";
    private static final Pattern REGION = Pattern.compile("-?\\d+_-?\\d+\\.(zip|xaero)");
    private static final Pattern SERVER_MW_DIR = Pattern.compile("mw\\$-?\\d+");
    private static final Pattern SERVER_MW_FILE = Pattern.compile("mw\\$-?\\d+(?:_.*)?\\.txt");
    private static final int MAX_ROOTS = 512;
    private static final int MAX_ENTRIES = 16384;
    private static final int MAX_TEXT = 2 * 1024 * 1024;
    private static final long MAX_COMPARE_BYTES = 32L * 1024 * 1024;

    private LanMapRoots() {}

    /** Managed includes a positively identified native root. Native legacy-renaming must skip it too. */
    public record Selection(String mapRoot, String waypointRoot, boolean mapManaged, boolean waypointManaged) {}

    private enum Store {
        MAP("world-map", "null", "server_config.txt"),
        WAYPOINT("minimap", "dim%0", "config.txt");

        final String folder;
        final String overworld;
        final String config;
        Store(String folder, String overworld, String config) {
            this.folder = folder;
            this.overworld = overworld;
            this.config = config;
        }
    }

    private enum Depth { IDENTITY, SAMPLE, ALL }
    private record Evidence(Map<String, Path> regions, Set<String> points, boolean personal,
                            boolean hasId, List<Path> regionFolders) {
        int size() { return regions.size() + points.size(); }
    }

    private record Choice(String name, boolean managed, boolean proven) {
        Choice(String name, boolean managed) { this(name, managed, managed); }
    }

    /** Shared across both stores and all candidate roots during this login. */
    private static final class Budget {
        int entries = MAX_ENTRIES;
        int archiveOpens = 1024;
        long textBytes = 8L * 1024 * 1024;
        long comparisonBytes = MAX_COMPARE_BYTES;
    }

    /** Call only for a confirmed cooperating integrated host, before Xaero opens its world. */
    public static Selection resolve(Path xaeroFolder, UUID worldId, int serverLevelId, String nativeRoot) {
        Selection original = new Selection(nativeRoot, nativeRoot, false, false);
        if (worldId == null || xaeroFolder == null || !safeName(nativeRoot)) return original;
        try {
            if (!directoryOrAbsent(xaeroFolder)) return original;
            return bind(xaeroFolder, worldId, serverLevelId, nativeRoot, original);
        } catch (IOException | DirectoryIteratorException | SecurityException | OverlappingFileLockException ex) {
            return original;
        }
    }

    private static boolean safeName(String name) {
        return name != null && name.startsWith(PREFIX) && name.length() <= 255
                && name.chars().noneMatch(c -> c < 32 || c == '/' || c == '\\' || c == ':')
                && !name.equals("Multiplayer_Any Address") && !name.equals("Multiplayer_Unknown")
                && !name.equals("Multiplayer_Empty Address");
    }

    private static boolean manual(Path root, Store store, String id, Budget budget) throws IOException {
        Path dimension = root.resolve(store.overworld);
        if (!directoryOrAbsent(root) || !directoryOrAbsent(dimension)) return true;
        return manualConfig(root.resolve(store.config), id, budget)
                || store == Store.MAP && manualConfig(dimension.resolve("dimension_config.txt"), id, budget);
    }

    private static List<Path> dimensionDirs(Path root, Store store, Budget budget) throws IOException {
        List<Path> dims = new ArrayList<>();
        if (attributes(root) == null) return dims;
        for (Path child : children(root, 256, budget)) {
            if (!Files.isDirectory(child, LinkOption.NOFOLLOW_LINKS)) continue;
            String name = child.getFileName().toString();
            if (store == Store.WAYPOINT) {
                if (name.startsWith("dim%")) dims.add(child);
            } else {
                if (name.equals("null") || name.startsWith("DIM")) dims.add(child);
            }
        }
        return dims;
    }

    // A prior claim or the UUID itself supplies provenance. Inspect dimension identity entries across
    // all dimensions (not only Overworld) so Nether/End/mod-dimension-only waypoints keep their root.
    private static String knownRoot(Path xaero, Store store, Properties claims, String key, String stable,
                                    String id, Budget budget) throws IOException {
        String name = claims.getProperty(key, stable);
        if (!safeName(name) || name.startsWith(STABLE_PREFIX) && !name.equals(stable)) return null;
        String suffix = key.substring(key.lastIndexOf('.'));
        for (String other : claims.stringPropertyNames()) {
            if (!other.equals(key) && other.endsWith(suffix) && name.equalsIgnoreCase(claims.getProperty(other))) return null;
        }
        Path root = xaero.resolve(store.folder).resolve(name);
        BasicFileAttributes attr = attributes(root);
        if (attr == null || !attr.isDirectory()) return null;
        boolean isStable = name.equals(stable);
        // The UUID-owned stable directory belongs exclusively to this save: never eject back to an
        // ephemeral IP root because of a stray spawn-based mw<x>,<y>,<z> file or multiworld confirm.
        if (isStable) return stable;
        if (manual(root, store, id, budget)) return null;
        Evidence evidence = inspectRoot(store, root, id, false, budget, Depth.IDENTITY);
        return evidence != null && evidence.hasId ? name : null;
    }

    // This ledger owns UUID-to-root associations only. No records, regions or Xaero config are written.
    // Both store claims commit together. The lock serializes clients sharing a profile directory.
    private static Selection bind(Path xaero, UUID uuid, int levelId, String nativeRoot, Selection original) throws IOException {
        Budget budget = new Budget();
        String id = "mw$" + levelId;
        String stable = STABLE_PREFIX + uuid;
        for (Store store : Store.values()) {
            Path layer = xaero.resolve(store.folder);
            if (!directoryOrAbsent(layer)) return original;
        }
        Path game = xaero.toAbsolutePath().getParent();
        Path parent = ownDirectory(ownDirectory(game.resolve("reforging")).resolve("lan-maps"));
        Path ledger = parent.resolve("roots.properties");
        try (FileChannel channel = FileChannel.open(parent.resolve("roots.lock"), StandardOpenOption.CREATE,
                StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS); FileLock lock = channel.tryLock()) {
            if (lock == null || !lock.isValid()) throw new IOException("Lost LAN roots lock");
            Properties claims = new Properties();
            if (attributes(ledger) != null) {
                try (var reader = new java.io.StringReader(String.join("\n", lines(ledger, budget)))) {
                    claims.load(reader);
                } catch (IllegalArgumentException invalid) {
                    throw new IOException("Invalid LAN roots ledger", invalid);
                }
            }
            if (claims.size() > 4096) throw new IOException("Large LAN roots ledger");
            String mapKey = uuid + "." + levelId + ".map";
            String pointKey = uuid + "." + levelId + ".waypoints";
            String knownMap = knownRoot(xaero, Store.MAP, claims, mapKey, stable, id, budget);
            String knownPoints = knownRoot(xaero, Store.WAYPOINT, claims, pointKey, stable, id, budget);
            if (knownMap != null && knownPoints != null)
                return new Selection(knownMap, knownPoints, true, true);
            // If only one side is proven, skip its legacy discovery too.
            Index maps = knownMap != null ? new Index() : new Index(xaero, Store.MAP, nativeRoot, stable, id, budget);
            Index points = knownPoints != null ? new Index() : new Index(xaero, Store.WAYPOINT, nativeRoot, stable, id, budget);
            if (maps.excluded.contains(stable) || points.excluded.contains(stable))
                return original;
            maps.excludeClaimed(claims, mapKey);
            points.excludeClaimed(claims, pointKey);
            String anchor = knownPoints != null ? knownPoints : points.uniquePersonalRoot();
            Choice map = knownMap != null ? new Choice(knownMap, true)
                    : maps.choose(nativeRoot, stable, anchor, claims.getProperty(mapKey), budget);
            Choice waypoint = knownPoints != null ? new Choice(knownPoints, true)
                    : points.choose(nativeRoot, stable, anchor, claims.getProperty(pointKey), budget);
            if (knownMap == null && maps.canBorrow(waypoint, stable) && !claims.containsKey(mapKey)) map = waypoint;
            if (knownPoints == null && points.canBorrow(map, stable) && !claims.containsKey(pointKey)) waypoint = map;
            boolean updated = remember(claims, mapKey, stable, map);
            updated |= remember(claims, pointKey, stable, waypoint);
            if (updated) {
                Path temp = Files.createTempFile(parent, "roots-", ".tmp");
                try {
                    try (var out = Files.newBufferedWriter(temp, StandardCharsets.UTF_8)) {
                        claims.store(out, "ReForging LAN map associations");
                    }
                    Files.move(temp, ledger, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                } finally {
                    Files.deleteIfExists(temp);
                }
            }
            return new Selection(map.name, waypoint.name, map.managed, waypoint.managed);
        }
    }

    private static Path ownDirectory(Path path) throws IOException {
        try {
            Files.createDirectory(path);
        } catch (FileAlreadyExistsException exists) {
            if (!Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) throw exists;
        }
        return path;
    }

    private static boolean remember(Properties claims, String key, String stable, Choice choice) {
        if (!choice.managed || !choice.proven || choice.name.equals(stable) || claims.containsKey(key)) return false;
        claims.setProperty(key, choice.name);
        return true;
    }

    private static final class Index {
        final Map<String, Evidence> proven = new HashMap<>();
        final Set<String> occupied = new HashSet<>();
        final Map<String, String> spellings = new HashMap<>();
        final Set<String> excluded = new HashSet<>();
        boolean otherStableMatches;

        Index() {}

        Index(Path xaero, Store store, String nativeRoot, String stable, String id, Budget budget) throws IOException {
            Path parent = xaero.resolve(store.folder);
            if (!directoryOrAbsent(parent)) throw new IOException("Unsafe Xaero store");
            for (Path root : children(parent, MAX_ROOTS, budget)) {
                String name = root.getFileName().toString();
                if (!name.startsWith(PREFIX)) continue;
                if (name.equalsIgnoreCase(stable) && !name.equals(stable))
                    throw new IOException("Ambiguous stable root casing");
                if (spellings.put(name.toLowerCase(Locale.ROOT), name) != null)
                    throw new IOException("Ambiguous Xaero root casing");
                occupied.add(name);
                if (!Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS)) {
                    excluded.add(name);
                    continue;
                }
                boolean isStable = name.equals(stable);
                if (!isStable && manual(root, store, id, budget)) {
                    // An unrelated old nativeRoot with manual settings must not be adopted,
                    // but must not stop this world from using its own UUID stable root either.
                    excluded.add(name);
                    continue;
                }
                Evidence evidence = inspectRoot(store, root, id, isStable, budget, Depth.SAMPLE);
                if (evidence == null) {
                    if (!isStable) excluded.add(name);
                } else if (name.startsWith(STABLE_PREFIX) && !isStable) {
                    if (evidence.size() != 0) otherStableMatches = true;
                } else if (evidence.size() != 0) {
                    proven.put(name, evidence);
                }
            }
        }

        void excludeClaimed(Properties claims, String key) {
            String suffix = key.substring(key.lastIndexOf('.'));
            for (String other : claims.stringPropertyNames()) {
                if (other.equals(key) || !other.endsWith(suffix)) continue;
                String claimed = claims.getProperty(other);
                String occupiedRoot = spellings.getOrDefault(claimed.toLowerCase(Locale.ROOT), claimed);
                proven.remove(occupiedRoot);
                excluded.add(occupiedRoot);
            }
        }

        String uniquePersonalRoot() {
            String found = null;
            for (var entry : proven.entrySet()) {
                if (!entry.getValue().personal) continue;
                if (found != null) return null;
                found = entry.getKey();
            }
            return found;
        }

        Choice choose(String nativeRoot, String stable, String personal, String bound, Budget budget) throws IOException {
            if (excluded.contains(stable)) return new Choice(nativeRoot, false);
            if (bound != null) {
                String actual = spellings.get(bound.toLowerCase(Locale.ROOT));
                if (actual != null && proven.containsKey(actual)) return new Choice(actual, true);
                return new Choice(stable, true);
            }
            if (occupied.contains(stable)) return new Choice(stable, true);
            if (otherStableMatches || proven.isEmpty()) return new Choice(stable, true);
            // The one root holding the player's own waypoints also identifies its matching map,
            // even when a rebuilt region at the current address has different compressed bytes.
            if (personal != null && proven.containsKey(personal)) return new Choice(personal, true);
            if (proven.size() == 1) return new Choice(proven.keySet().iterator().next(), true);
            // A superset must contain every actual waypoint and every byte of each shared region.
            try {
                for (var entry : proven.entrySet()) {
                    Evidence sample = entry.getValue();
                    for (Path folder : sample.regionFolders) {
                        collectRegions(folder, sample.regions, budget, Depth.ALL);
                    }
                }
            } catch (LimitReached limit) {
                return ambiguous(nativeRoot, stable);
            }
            String local = spellings.get(nativeRoot.toLowerCase(Locale.ROOT));
            var richest = proven.entrySet().stream().min(java.util.Comparator
                    .<Map.Entry<String, Evidence>>comparingInt(e -> e.getValue().size()).reversed()
                    .thenComparing(e -> !e.getKey().equals(local))
                    .thenComparing(Map.Entry::getKey)).orElseThrow();
            for (var entry : proven.entrySet()) {
                if (entry.getKey().equals(richest.getKey())) continue;
                if (!containsHistory(richest.getValue(), entry.getValue(), budget)) {
                    return ambiguous(nativeRoot, stable);
                }
            }
            return new Choice(richest.getKey(), true);
        }

        private Choice ambiguous(String nativeRoot, String stable) {
            String local = spellings.get(nativeRoot.toLowerCase(Locale.ROOT));
            return new Choice(proven.containsKey(local) ? local : stable, true, false);
        }

        boolean canBorrow(Choice other, String stable) {
            String actual = spellings.getOrDefault(other.name.toLowerCase(Locale.ROOT), other.name);
            return other.proven && other.managed && !other.name.equals(stable) && !otherStableMatches && proven.isEmpty()
                    && !occupied.contains(stable) && !occupied.contains(actual) && !excluded.contains(actual);
        }
    }

    /** Inspects all dimension folders inside a root. null means another server level ID occupies this legacy root. */
    private static Evidence inspectRoot(Store store, Path root, String id, boolean isStable,
                                        Budget budget, Depth depth) throws IOException {
        Map<String, Path> regions = new HashMap<>();
        Set<String> points = new HashSet<>();
        boolean personal = false;
        boolean hasId = false;
        List<Path> regionFolders = new ArrayList<>();
        for (Path dimension : dimensionDirs(root, store, budget)) {
            String dimName = dimension.getFileName().toString();
            boolean sawForeignServerId = false;
            boolean sawLegacyConflict = false;
            boolean dimHasId = false;
            for (Path entry : children(dimension, MAX_ENTRIES, budget)) {
                String name = entry.getFileName().toString();
                if (store == Store.MAP) {
                    if (name.equals(id)) {
                        if (!Files.isDirectory(entry, LinkOption.NOFOLLOW_LINKS)) {
                            if (!isStable) return null;
                            continue;
                        }
                        dimHasId = true;
                        hasId = true;
                        regionFolders.add(entry);
                        if (depth != Depth.IDENTITY) collectRegions(entry, regions, budget, depth, dimName + "/");
                    } else if (SERVER_MW_DIR.matcher(name).matches()) {
                        sawForeignServerId = true;
                    } else if (name.startsWith("cm$") || REGION.matcher(name).matches()) {
                        sawLegacyConflict = true;
                    }
                } else if (name.endsWith(".txt") && (name.startsWith("mw") || name.startsWith("cm$") || name.equals("waypoints.txt"))) {
                    if (name.equals(id + ".txt") || name.startsWith(id + "_")) {
                        if (!Files.isRegularFile(entry, LinkOption.NOFOLLOW_LINKS)) {
                            if (!isStable) return null;
                            continue;
                        }
                        dimHasId = true;
                        hasId = true;
                        if (depth == Depth.IDENTITY) continue;
                        for (String line : lines(entry, budget)) {
                            if (!line.startsWith("waypoint:")) continue;
                            String[] fields = line.split(":", 11);
                            if (fields.length < 10 || fields[1].isBlank()) continue;
                            try {
                                Integer.parseInt(fields[3]);
                                // Xaero uses "~" for omitted Y coordinates in valid waypoints.
                                if (!"~".equals(fields[4])) Integer.parseInt(fields[4]);
                                Integer.parseInt(fields[5]);
                                int purpose = Integer.parseInt(fields[8]);
                                if (purpose < 0 || purpose > 3) continue;
                                personal |= purpose == 0;
                                points.add(dimName + "/" + name + "\n" + line);
                            } catch (NumberFormatException malformed) {
                                // An incomplete save line cannot identify a personal waypoint.
                            }
                        }
                    } else if (SERVER_MW_FILE.matcher(name).matches()) {
                        sawForeignServerId = true;
                    } else if (name.startsWith("cm$") || name.equals("waypoints.txt")) {
                        sawLegacyConflict = true;
                    }
                }
            }
            // Legacy roots holding a different server level ID (or flat/custom non-ID data without our ID)
            // belong to another world and must not be adopted. A stray spawn-based mw<x>,<y>,<z> file
            // created before LevelMapProperties arrived does not invalidate a root that holds our mw$<id>.
            if (!isStable && (sawForeignServerId || (sawLegacyConflict && !dimHasId))) {
                return null;
            }
        }
        return new Evidence(regions, points, personal, hasId, regionFolders);
    }

    private static void collectRegions(Path world, Map<String, Path> regions, Budget budget, Depth depth) throws IOException {
        String prefix = world.getParent() != null ? world.getParent().getFileName().toString() + "/" : "";
        collectRegions(world, regions, budget, depth, prefix);
    }

    private static void collectRegions(Path world, Map<String, Path> regions, Budget budget, Depth depth, String prefix) throws IOException {
        scanRegionFiles(world, world, regions, budget, depth, prefix);
        if (depth == Depth.SAMPLE && !regions.isEmpty()) return;
        Path caves = world.resolve("caves");
        if (!directoryOrAbsent(caves)) throw new IOException("Unsafe cave data");
        for (Path layer : children(caves, 512, budget)) {
            if (Files.isDirectory(layer, LinkOption.NOFOLLOW_LINKS))
                scanRegionFiles(world, layer, regions, budget, depth, prefix);
            if (depth == Depth.SAMPLE && !regions.isEmpty()) return;
        }
    }

    private static void scanRegionFiles(Path world, Path dir, Map<String, Path> regions, Budget budget,
                                        Depth depth, String prefix) throws IOException {
        // DirectoryStream allows a one-region sample to finish without enumerating a huge map.
        try (var entries = Files.newDirectoryStream(dir)) {
            for (Path path : entries) {
                if (--budget.entries < 0) throw new LimitReached();
                if (!REGION.matcher(path.getFileName().toString()).matches()) continue;
                BasicFileAttributes attr = attributes(path);
                if (attr == null || !attr.isRegularFile() || attr.size() == 0) continue;
                if (path.getFileName().toString().endsWith(".zip")) {
                    if (--budget.archiveOpens < 0) throw new LimitReached();
                    try (ZipInputStream zip = new ZipInputStream(Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS))) {
                        var entry = zip.getNextEntry();
                        if (entry == null || !"region.xaero".equals(entry.getName()) || zip.read() < 0) continue;
                    } catch (java.util.zip.ZipException invalid) {
                        continue;
                    }
                }
                regions.put(prefix + world.relativize(path), path);
                if (depth == Depth.SAMPLE) return;
            }
        }
    }

    private static final class LimitReached extends IOException {
        private static final long serialVersionUID = 1L;
    }

    private static boolean containsHistory(Evidence larger, Evidence smaller, Budget budget) throws IOException {
        if (larger.size() < smaller.size() || !larger.points.containsAll(smaller.points)
                || !larger.regions.keySet().containsAll(smaller.regions.keySet())) return false;
        for (var entry : smaller.regions.entrySet()) {
            Path a = larger.regions.get(entry.getKey());
            Path b = entry.getValue();
            long size = Files.size(a);
            if (size != Files.size(b) || size > budget.comparisonBytes) return false;
            budget.comparisonBytes -= size;
            if (Files.mismatch(a, b) != -1) return false;
        }
        return true;
    }

    private static boolean manualConfig(Path path, String id, Budget budget) throws IOException {
        if (attributes(path) == null) return false;
        for (String line : lines(path, budget)) {
            String[] kv = line.split(":", 2);
            if (kv.length != 2) continue;
            boolean manual = switch (kv[0]) {
                case "ignoreServerLevelId" -> !kv[1].equals("false");
                case "multiworldType" -> !kv[1].equals("0");
                // Only reject confirmed/auto bindings when they point to a different server level ID.
                case "confirmedMultiworld" -> SERVER_MW_DIR.matcher(kv[1]).matches() && !kv[1].equals(id);
                case "autoMWBinding" -> {
                    int colon = kv[1].indexOf(':');
                    String target = colon >= 0 ? kv[1].substring(colon + 1) : kv[1];
                    yield SERVER_MW_DIR.matcher(target).matches() && !target.equals(id);
                }
                default -> false;
            };
            if (manual) return true;
        }
        return false;
    }

    private static List<String> lines(Path file, Budget budget) throws IOException {
        BasicFileAttributes attr = attributes(file);
        if (attr == null || !attr.isRegularFile() || attr.size() > MAX_TEXT) throw new IOException("Unsafe Xaero text");
        try (InputStream in = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
            int allowed = (int) Math.min(MAX_TEXT, budget.textBytes);
            byte[] bytes = in.readNBytes(allowed + 1);
            budget.textBytes -= bytes.length;
            if (bytes.length > allowed) throw new IOException("Oversized Xaero text");
            return new String(bytes, StandardCharsets.UTF_8).lines().toList();
        }
    }

    private static BasicFileAttributes attributes(Path path) throws IOException {
        try {
            return Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        } catch (NoSuchFileException missing) {
            return null;
        }
    }

    private static boolean directoryOrAbsent(Path path) throws IOException {
        BasicFileAttributes a = attributes(path);
        return a == null || a.isDirectory();
    }

    private static List<Path> children(Path parent, int limit, Budget budget) throws IOException {
        if (attributes(parent) == null) return List.of();
        List<Path> result = new ArrayList<>();
        try (var children = Files.newDirectoryStream(parent)) {
            for (Path child : children) {
                if (result.size() == limit || --budget.entries < 0) throw new LimitReached();
                result.add(child);
            }
        }
        return result;
    }
}
