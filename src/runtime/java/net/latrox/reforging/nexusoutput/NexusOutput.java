package net.latrox.reforging.nexusoutput;

import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;

/** Shared output-slot contract for the native crusher and auto compactor. */
public final class NexusOutput {
    private NexusOutput() {}

    public static boolean fits(ItemStack result, int bonus, int slot, Container inventory) {
        ItemStack stored = inventory.getItem(slot);
        if (result.isEmpty() || bonus < 0 || (!stored.isEmpty() && !ItemStack.isSameItemSameComponents(result, stored))) {
            return false;
        }
        long total = (long) stored.getCount() + result.getCount() + bonus;
        return total <= Math.min(result.getMaxStackSize(), inventory.getMaxStackSize());
    }

    /** Called on the same server thread after fits and input consumption. */
    public static void append(int slot, ItemStack result, Container inventory) {
        inventory.setItem(slot, result.copyWithCount(inventory.getItem(slot).getCount() + result.getCount()));
    }
}
