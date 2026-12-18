package net.latrox.reforging.tbcompat;

import com.tiviacz.travelersbackpack.client.screens.buttons.EquipButton;
import com.tiviacz.travelersbackpack.client.screens.buttons.SleepingBagButton;
import com.tiviacz.travelersbackpack.inventory.BackpackWrapper;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;

/** Client-only Traveler's Backpack UI helpers kept separate from server-loaded classes. */
public final class TravelersBackpackClientCompat {
    private TravelersBackpackClientCompat() {}

    /** Keep SleepingBagButton directly visible and clickable alongside EquipButton/MoreButton. */
    public static boolean isAlwaysVisibleButton(Object button) {
        return button instanceof EquipButton || button instanceof SleepingBagButton;
    }

    /** Fallback to local player if ClientLevel UUID lookup ever returns null on the client. */
    public static Player resolveClientOwner(BackpackWrapper wrapper) {
        Player owner = wrapper.getBackpackOwner();
        return owner != null ? owner : Minecraft.getInstance().player;
    }
}
