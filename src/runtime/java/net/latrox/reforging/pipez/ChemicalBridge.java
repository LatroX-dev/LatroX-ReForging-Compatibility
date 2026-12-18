package net.latrox.reforging.pipez;

import de.maxhenkel.pipez.capabilities.ModCapabilities;
import mekanism.common.capabilities.Capabilities;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.transfer.access.ItemAccess;

final class ChemicalBridge {
    private ChemicalBridge() {}

    static void register(IEventBus bus) {
        bus.addListener(EventPriority.LOWEST, ChemicalBridge::registerCapabilities);
    }

    private static void registerCapabilities(RegisterCapabilitiesEvent event) {
        var nativeBlock = Capabilities.CHEMICAL.block();
        var nativeItem = Capabilities.CHEMICAL.item();
        Block[] blocks = BuiltInRegistries.BLOCK.stream()
                .filter(b -> event.isBlockRegistered(nativeBlock, b))
                .toArray(Block[]::new);
        Item[] items = BuiltInRegistries.ITEM.stream()
                .filter(i -> event.isItemRegistered(nativeItem, i))
                .toArray(Item[]::new);
        var block = ModCapabilities.CHEMICAL_HANDLER_CAPABILITY;
        event.registerBlock(block, (level, pos, state, be, side) ->
                ChemicalView.of(nativeBlock.getCapability(level, pos, state, be, side)), blocks);
        event.registerItem(ModCapabilities.CHEMICAL_HANDLER_ITEM_CAPABILITY,
                (stack, ignored) -> ChemicalView.of(ItemAccess.forStack(stack).getCapability(nativeItem)), items);
        event.setProxyable(block);
    }
}
