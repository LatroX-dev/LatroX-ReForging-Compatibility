package net.latrox.reforging.materialemi;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.emi.emi.api.EmiEntrypoint;
import dev.emi.emi.api.EmiPlugin;
import dev.emi.emi.api.EmiRegistry;
import dev.emi.emi.api.stack.EmiStack;
import java.io.IOException;
import java.io.Reader;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import org.slf4j.LoggerFactory;

/** Loads the pack's explicit material policy only when EMI registers on the ready client. */
@EmiEntrypoint
public final class MaterialEmiPlugin implements EmiPlugin {
    private static final Identifier RESOURCE = Identifier.parse("reforging:emi/material_groups.json");

    @Override
    public void register(EmiRegistry registry) {
        // Never retain a previous world's/resource pack's policy after a failed reload.
        MaterialRecipeLookup.replaceGroups(Map.of());
        var resource = Minecraft.getInstance().getResourceManager().getResource(RESOURCE);
        if (resource.isEmpty()) return;
        try (Reader reader = resource.get().openAsReader()) {
            MaterialRecipeLookup.replaceGroups(readGroups(JsonParser.parseReader(reader).getAsJsonObject()));
        } catch (IOException | RuntimeException error) {
            LoggerFactory.getLogger("ReForgingMaterialRecipes").warn(
                    "Cannot load material recipe navigation; retaining native EMI lookup", error);
        }
    }

    private static Map<Identifier, List<EmiStack>> readGroups(JsonObject root) {
        Map<Identifier, List<EmiStack>> result = new LinkedHashMap<>();
        var policy = MaterialGroupPolicy.read(root,
                id -> BuiltInRegistries.ITEM.containsKey(Identifier.parse(id)));
        for (var entry : policy.entrySet()) {
            List<EmiStack> stacks = entry.getValue().stream()
                    .map(id -> EmiStack.of(BuiltInRegistries.ITEM.getValue(Identifier.parse(id)))).toList();
            if (stacks.stream().anyMatch(EmiStack::isEmpty)) throw new IllegalArgumentException("Empty material member");
            result.put(Identifier.parse(entry.getKey()), stacks);
        }
        return Map.copyOf(result);
    }
}
