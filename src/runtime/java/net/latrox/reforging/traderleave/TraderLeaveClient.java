package net.latrox.reforging.traderleave;

import java.lang.ref.WeakReference;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.MerchantScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.inventory.MerchantMenu;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

/** The client-side MerchantMenu has a ClientSideMerchant; remember the actual interaction instead. */
@EventBusSubscriber(modid = "reforging_viewer_runtime", value = Dist.CLIENT)
public final class TraderLeaveClient {
    private static WeakReference<LivingEntity> lastTrader = new WeakReference<>(null);
    private static WeakReference<MerchantMenu> activeMenu = new WeakReference<>(null);
    private static int interactionTick;
    private static boolean awaitingOpen;

    private TraderLeaveClient() {}

    public static int buttonId(Entity target, MerchantScreen screen) {
        return TraderLeaveGuard.requestId(screen.getMenu(), target);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void interacted(PlayerInteractEvent.EntityInteract event) {
        remember(event, event.getTarget());
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void interactedAt(PlayerInteractEvent.EntityInteractSpecific event) {
        remember(event, event.getTarget());
    }

    private static void remember(PlayerInteractEvent event, Entity target) {
        if (!(event.getEntity() instanceof LocalPlayer player) || player != Minecraft.getInstance().player
                || !ModList.get().isLoaded("wanderingtradermayleave")) return;
        LivingEntity trader = target instanceof LivingEntity living && TraderLeaveGuard.eligibleMerchant(living) ? living : null;
        lastTrader = new WeakReference<>(trader);
        activeMenu.clear();
        interactionTick = player.tickCount;
        awaitingOpen = trader != null;
    }

    public static Entity candidate(MerchantScreen screen) {
        LocalPlayer player = Minecraft.getInstance().player;
        MerchantMenu menu = screen.getMenu();
        LivingEntity trader = lastTrader.get();
        if (screen.getClass() != MerchantScreen.class || menu.getClass() != MerchantMenu.class || player == null
                || player.containerMenu != menu || trader == null || trader.level() != player.level()
                || !trader.isAlive() || trader.isRemoved() || player.distanceToSqr(trader) > 100.0
                || !TraderLeaveGuard.eligibleMerchant(trader)) {
            awaitingOpen = false;
            return null;
        }
        if (activeMenu.get() == menu) return trader; // GUI resize/reinitialization of this specific menu.
        if (!awaitingOpen || player.tickCount - interactionTick > 200) return null;
        activeMenu = new WeakReference<>(menu);
        awaitingOpen = false;
        return trader;
    }
}
