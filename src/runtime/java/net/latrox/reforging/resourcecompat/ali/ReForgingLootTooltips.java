package net.latrox.reforging.resourcecompat.ali;

import com.google.gson.JsonElement;
import com.mojang.datafixers.util.Either;
import com.mojang.serialization.JsonOps;
import com.yanny.aci.tooltip.TooltipBuilder;
import com.yanny.ali.api.AliEntrypoint;
import com.yanny.ali.plugin.glm.IGlobalLootModifierPlugin;
import net.latrox.reforging.resourcecompat.loot.ReForgingLootAdapters;
import com.yanny.ali.api.IServerRegistry;
import com.yanny.ali.api.IServerUtils;
import com.yanny.ali.language.Lang;
import java.util.List;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.StringRepresentable;

/** Discovered only by Advanced Loot Info. No game registries or loot tables are modified. */
@AliEntrypoint
public final class ReForgingLootTooltips implements IGlobalLootModifierPlugin {
    private static final List<String> FISH = List.of("ancientscale", "battlegill", "devilfish", "islehopper",
            "plentifin", "pondie", "splashtail", "stormfish", "wildsplash", "wrecker");

    @Override public String getModId() {
        return "reforging_resource_compat";
    }

    @Override public void registerServer(IServerRegistry registry) {
        for (String fish : FISH) register(registry, "fishofthieves:" + fish + "/variant");
        register(registry, "vibrantparrots:parrot/variant");
        register(registry, "patchouli:book");
        register(registry, "stellaris:sd_card_name");
        register(registry, "thaumaturge:crystal_aspect");
        ReForgingLootAdapters.registerEntries(registry);
        net.latrox.reforging.resourcecompat.loot.SpiritTrades.register(registry);
        net.latrox.reforging.resourcecompat.loot.ContextualEntries.register(registry);
        net.latrox.reforging.resourcecompat.loot.AffiliationEntries.register(registry);
        net.latrox.reforging.resourcecompat.loot.DropConditions.register(registry);
        net.latrox.reforging.resourcecompat.loot.TradingSources.register(registry);
    }

    @Override public void registerGlobalLootModifier(IRegistry registry) {
        ReForgingLootAdapters.registerModifiers(registry);
        net.latrox.reforging.resourcecompat.loot.TableDrops.register(registry);
        net.latrox.reforging.resourcecompat.loot.AdditionalLootDrops.register(registry);
        net.latrox.reforging.resourcecompat.loot.RopeLoot.register(registry);
        net.latrox.reforging.resourcecompat.loot.UnifiedLoot.register(registry);
        net.latrox.reforging.resourcecompat.loot.ContextualDrops.register(registry);
        net.latrox.reforging.resourcecompat.loot.SupplementalDrops.register(registry);
    }

    private static void register(IServerRegistry registry, String key) {
        BuiltInRegistries.DATA_COMPONENT_TYPE.getOptional(Identifier.parse(key))
                .ifPresent(type -> bind(registry, type));
    }

    private static <T> void bind(IServerRegistry registry, DataComponentType<T> type) {
        registry.registerDataComponentTypeTooltip(type, (utils, value) -> tooltip(utils, type, value));
    }

    private static <T> TooltipBuilder tooltip(IServerUtils utils, DataComponentType<T> type, T value) {
        // Vibrant Parrots stores either the vanilla enum or a custom variant holder.
        Object variant = value instanceof Either<?, ?> choice ? choice.map(left -> left, right -> right) : value;
        if (variant instanceof Holder<?> holder && holder.unwrapKey().isPresent()) {
            // Resolve the actual registry key, not the mod's unregistered variant implementation.
            return utils.getValueTooltip(utils, holder.unwrapKey().orElseThrow()).key(Lang.Value.VALUE);
        }
        if (variant instanceof Identifier id) return utils.getValueTooltip(utils, id).key(Lang.Value.VALUE);
        if (variant instanceof StringRepresentable named) return TooltipBuilder.value(named.getSerializedName()).key(Lang.Value.VALUE);
        if (variant instanceof String text) {
            return TooltipBuilder.component(utils.lookupProvider(), Component.literal(text)).key(Lang.Value.VALUE);
        }

        // Read the optional mod's own persistent representation, without linking its classes.
        var codec = type.codec();
        if (codec == null) return TooltipBuilder.error("No persistent component data");
        return codec.encodeStart(utils.lookupProvider().createSerializationContext(JsonOps.INSTANCE), value)
                .result().map(ReForgingLootTooltips::encodedTooltip)
                .orElseGet(() -> TooltipBuilder.error("Component data unavailable"));
    }

    private static TooltipBuilder encodedTooltip(JsonElement data) {
        if (data.isJsonObject()) {
            var object = data.getAsJsonObject();
            if (object.has("aspect") && object.get("aspect").isJsonPrimitive()) {
                // Thaumaturge omits an amount of one in its AspectInstance codec.
                int amount = object.has("amount") ? object.get("amount").getAsInt() : 1;
                return TooltipBuilder.value(object.get("aspect").getAsString()).key(Lang.Value.VALUE)
                        .add(TooltipBuilder.value(amount).key(Lang.Value.AMOUNT));
            }
        }
        return TooltipBuilder.value(data.isJsonPrimitive() ? data.getAsString() : data.toString()).key(Lang.Value.VALUE);
    }
}
