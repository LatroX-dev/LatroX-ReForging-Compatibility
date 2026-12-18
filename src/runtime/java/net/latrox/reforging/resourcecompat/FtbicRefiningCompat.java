package net.latrox.reforging.resourcecompat;

import com.google.gson.JsonPrimitive;
import com.mojang.serialization.JsonOps;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.event.ModifyDefaultComponentsEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

/**
 * Keeps FTBiC's data-component-based refining forms (crushed ore, washed ore, refined concentrate)
 * aligned with ReSource Unified without hard compile-time dependencies on either mod.
 */
public final class FtbicRefiningCompat {
    private static final Identifier REFINING_MATERIAL_ID = Identifier.fromNamespaceAndPath("ftbic", "refining_material");

    public static final List<String> DEFAULT_COMPONENT_METALS = List.of(
            "aluminum", "blazegold", "boron", "chromium", "copper", "desh",
            "eclipsealloy", "ferricore", "gold", "iesnium", "iridium", "iron",
            "lead", "naquadah", "nickel", "novite", "osmium", "platinum",
            "plutonium", "silver", "tin", "titanium", "uranium", "zinc");

    public static final List<String> NATIVE_FTBIC_METALS = List.of(
            "aluminum", "copper", "gold", "iron", "lead",
            "nickel", "silver", "tin", "uranium", "zinc");

    private static final Map<String, Identifier> FORM_TARGETS = Map.of(
            "concentrate", Identifier.fromNamespaceAndPath("ftbic", "refined_concentrate"),
            "crushed_ore", Identifier.fromNamespaceAndPath("ftbic", "crushed_ore"),
            "washed_ore", Identifier.fromNamespaceAndPath("ftbic", "washed_ore"));

    private static final Map<ServerPlayer, Integer> OBSERVED_INVENTORY = new WeakHashMap<>();

    private record Rule(Item target, Identifier material) {}

    private static volatile Map<Item, Rule> cachedRules;

    private FtbicRefiningCompat() {}

    static void applyDefaults(ModifyDefaultComponentsEvent event) {
        var holder = BuiltInRegistries.DATA_COMPONENT_TYPE.get(REFINING_MATERIAL_ID);
        if (holder.isEmpty()) return;
        applyTypedDefaults(event, holder.get().value());
    }

    private static <T> void applyTypedDefaults(ModifyDefaultComponentsEvent event, DataComponentType<T> type) {
        var codec = type.codec();
        if (codec == null) return;
        for (String metal : DEFAULT_COMPONENT_METALS) {
            Identifier material = Identifier.fromNamespaceAndPath("c", metal);
            T encoded = codec.parse(JsonOps.INSTANCE, new JsonPrimitive(material.toString())).result().orElse(null);
            if (encoded == null) continue;
            for (String form : FORM_TARGETS.keySet()) {
                Identifier itemId = Identifier.fromNamespaceAndPath("resourceunified", metal + "_" + form);
                BuiltInRegistries.ITEM.get(itemId).ifPresent(itemHolder ->
                        event.modify(itemHolder.value(), (builder, context, targetItem) -> builder.set(type, encoded)));
            }
        }
    }

    private static Map<Item, Rule> rules() {
        Map<Item, Rule> existing = cachedRules;
        if (existing != null) return existing;
        synchronized (FtbicRefiningCompat.class) {
            if (cachedRules != null) return cachedRules;
            var map = new IdentityHashMap<Item, Rule>();
            if (BuiltInRegistries.DATA_COMPONENT_TYPE.containsKey(REFINING_MATERIAL_ID)) {
                for (String metal : NATIVE_FTBIC_METALS) {
                    Identifier material = Identifier.fromNamespaceAndPath("c", metal);
                    for (var entry : FORM_TARGETS.entrySet()) {
                        var src = BuiltInRegistries.ITEM.get(
                                Identifier.fromNamespaceAndPath("resourceunified", metal + "_" + entry.getKey()));
                        var dst = BuiltInRegistries.ITEM.get(entry.getValue());
                        if (src.isPresent() && dst.isPresent() && src.get().value() != dst.get().value()) {
                            map.put(src.get().value(), new Rule(dst.get().value(), material));
                        }
                    }
                }
            }
            cachedRules = Collections.unmodifiableMap(map);
            return cachedRules;
        }
    }

    /** Reifies a legacy material-specific refining stack as its native FTBiC stack with {@code ftbic:refining_material}. */
    public static ItemStack convert(ItemStack source) {
        if (source == null || source.isEmpty()) return source;
        Rule rule = rules().get(source.getItem());
        if (rule == null) return source;
        var typeHolder = BuiltInRegistries.DATA_COMPONENT_TYPE.get(REFINING_MATERIAL_ID);
        return typeHolder.isPresent() ? convertTyped(source, rule.target(), rule.material(), typeHolder.get().value()) : source;
    }

    private static <T> ItemStack convertTyped(ItemStack source, Item target, Identifier material, DataComponentType<T> type) {
        var stored = source.get(type);
        if (stored != null && !material.equals(stored)) return source;
        var patch = source.getComponentsPatch();
        for (var entry : patch.entrySet()) {
            var component = entry.getKey();
            if (entry.getValue().isEmpty() || (component != type
                    && component != DataComponents.CUSTOM_NAME && component != DataComponents.LORE)) {
                return source;
            }
        }
        T value = stored;
        if (value == null) {
            var codec = type.codec();
            if (codec == null) return source;
            value = codec.parse(JsonOps.INSTANCE, new JsonPrimitive(material.toString())).result().orElse(null);
            if (value == null) return source;
        }
        var result = new ItemStack(target, source.getCount());
        if (!patch.isEmpty()) result.applyComponents(patch);
        result.set(type, value);
        return result.getCount() <= result.getMaxStackSize() ? result : source;
    }

    static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (player.isCreative() || player.isSpectator()) return;
        if (rules().isEmpty()) return;
        var inv = player.getInventory();
        int revision = inv.getTimesChanged();
        Integer previous = OBSERVED_INVENTORY.get(player);
        boolean inventoryChanged = previous == null || previous != revision;
        if (!inventoryChanged && (player.tickCount % 5 != 0)) return;
        boolean changed = false;
        int slots = inv.getNonEquipmentItems().size();
        for (int i = 0; i < slots; i++) {
            var current = inv.getItem(i);
            var converted = convert(current);
            if (converted != current) {
                inv.setItem(i, converted);
                changed = true;
            }
        }
        var offhand = player.getOffhandItem();
        var convertedOffhand = convert(offhand);
        if (convertedOffhand != offhand) {
            player.setItemInHand(InteractionHand.OFF_HAND, convertedOffhand);
            changed = true;
        }
        if (changed) {
            inv.setChanged();
            player.containerMenu.broadcastChanges();
        }
        OBSERVED_INVENTORY.put(player, inv.getTimesChanged());
    }
}
