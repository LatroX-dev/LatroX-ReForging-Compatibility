package net.latrox.reforging.materialemi;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/** Validates the explicit pack policy independently of client or item class initialization. */
public final class MaterialGroupPolicy {
    private MaterialGroupPolicy() {}

    public static Map<String, List<String>> read(JsonObject root, Predicate<String> present) {
        if (!root.has("schema") || root.get("schema").getAsInt() != 1) {
            throw new IllegalArgumentException("Unsupported material policy schema");
        }
        Map<String, List<String>> result = new LinkedHashMap<>();
        Set<String> claimed = new HashSet<>();
        for (JsonElement entry : root.getAsJsonArray("groups")) {
            JsonObject group = entry.getAsJsonObject();
            String canonical = itemId(group.get("canonical"));
            LinkedHashSet<String> declared = new LinkedHashSet<>();
            for (JsonElement member : group.getAsJsonArray("members")) {
                String id = itemId(member);
                if (!declared.add(id)) throw new IllegalArgumentException("Repeated material member: " + id);
                if (!claimed.add(id)) throw new IllegalArgumentException("Overlapping material groups: " + id);
            }
            if (!declared.contains(canonical)) throw new IllegalArgumentException("Canonical material is not a member: " + canonical);
            // A removed optional mod must not turn its absent item into the default air entry.
            if (!present.test(canonical)) continue;
            ArrayList<String> members = new ArrayList<>();
            members.add(canonical);
            for (String id : declared) if (!id.equals(canonical) && present.test(id)) members.add(id);
            if (members.size() < 2) continue;
            List<String> immutable = List.copyOf(members);
            for (String id : members) result.put(id, immutable);
        }
        return Map.copyOf(result);
    }

    private static String itemId(JsonElement element) {
        if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isString()) {
            throw new IllegalArgumentException("Expected material item ID");
        }
        String id = element.getAsString();
        if (!id.matches("[a-z0-9_.-]+:[a-z0-9/._-]+")) throw new IllegalArgumentException("Invalid material item ID: " + id);
        return id;
    }
}
