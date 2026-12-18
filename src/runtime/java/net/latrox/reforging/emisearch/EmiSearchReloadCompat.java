package net.latrox.reforging.emisearch;

import dev.emi.emi.screen.widget.EmiSearchWidget;
import net.minecraft.client.Minecraft;

/** Keep the worker's completion order, but read and update UI state on its owning thread. */
public final class EmiSearchReloadCompat {
    private EmiSearchReloadCompat() {}

    public static void update(EmiSearchWidget widget) {
        Minecraft client = Minecraft.getInstance();
        ReloadUiGate.run(widget::update, client::isSameThread, client, 10_000L);
    }
}
