package net.latrox.reforging.resourcecompat.alitrade;

import com.yanny.ali.manager.AliServerRegistry;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.EntityType;

public final class ProfessionPages {
    private ProfessionPages() {}

    static boolean inactive(Identifier id, String provider, boolean villager, boolean empty, boolean overrides) {
        return villager && empty && !overrides && provider.equals("com.yanny.ali.plugin.Plugin")
                && id.getNamespace().equals("minecraft") && (id.getPath().equals("nitwit") || id.getPath().equals("none"));
    }

    public static Map<Identifier, AliServerRegistry.Trades> forDisplay(AliServerRegistry registry) {
        var registered = registry.getTrades();
        try {
            var field = AliServerRegistry.class.getDeclaredField("tradeOverrides");
            if (!field.trySetAccessible() || !(field.get(registry) instanceof List<?> overrides)
                    || !overrides.isEmpty()) return registered;
        } catch (ReflectiveOperationException unknown) {
            return registered;
        }
        var result = new LinkedHashMap<>(registered);
        for (String name : List.of("nitwit", "none")) {
            var id = Identifier.withDefaultNamespace(name);
            var profession = BuiltInRegistries.VILLAGER_PROFESSION.getOptional(id);
            var source = registered.get(id);
            if (source != null && profession.isPresent()
                    && inactive(id, source.levels().getClass().getNestHost().getName(),
                    source.entityType() == EntityType.VILLAGER, profession.get().tradeSetsByLevel().isEmpty(), false)) {
                result.remove(id);
            }
        }
        return result;
    }
}
