package net.latrox.reforging.resourcecompat;

import com.google.common.collect.BiMap;
import java.util.Set;
import net.blay09.mods.farmingforblockheads.loot.ModLootContextParams;
import net.latrox.reforging.resourcecompat.mixin.LootContextRegistryAccessor;
import net.minecraft.resources.Identifier;
import net.minecraft.util.context.ContextKeySet;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;

/** Expose the shipping bin's actual parameter set to the loot-table codec before data is loaded. */
@EventBusSubscriber(modid = "reforging_resource_compat")
public final class ShippingContext {
    public static final Identifier ID = Identifier.parse("reforging_resource_compat:shipping_bin");
    private static volatile boolean registered;

    private ShippingContext() {}

    @SubscribeEvent
    public static void onCommonSetup(FMLCommonSetupEvent event) {
        if (ModList.get().isLoaded("farmingforblockheads")) {
            event.enqueueWork(ShippingContext::register);
        }
    }

    private static void register() {
        var shipping = ModLootContextParams.SHIPPING_BIN_CONTEXT;
        var keys = Set.of(LootContextParams.ORIGIN, ModLootContextParams.SHIPMENT_VALUE,
                ModLootContextParams.SHIPMENT_ITEMS);
        if (shipping.required().equals(keys) && shipping.allowed().equals(keys)) {
            registered = bind(LootContextRegistryAccessor.reforging$contexts(), shipping);
        }
    }

    static boolean bind(BiMap<Identifier, ContextKeySet> contexts, ContextKeySet shipping) {
        // Never displace a provider that already owns this ID or this context.
        if (contexts.containsKey(ID)) return contexts.get(ID) == shipping;
        if (contexts.containsValue(shipping)) return false;
        contexts.put(ID, shipping);
        return true;
    }

    public static boolean registered() {
        return registered;
    }
}
