package net.latrox.reforging.emilifecycle;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.minecraft.client.multiplayer.ClientLevel;

@Mod(value = "reforging_emi_lifecycle", dist = Dist.CLIENT)
public final class EmiLifecycleCompat {
    public EmiLifecycleCompat() {
        NeoForge.EVENT_BUS.addListener(EmiLifecycleCompat::onLogout);
        NeoForge.EVENT_BUS.addListener(EmiLifecycleCompat::onUnload);
        NeoForge.EVENT_BUS.addListener(EmiLifecycleCompat::onLoad);
        NeoForge.EVENT_BUS.addListener(EmiLifecycleCompat::onTick);
    }

    private static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        EmiLifecycleCoordinator.invalidate();
    }

    private static void onUnload(LevelEvent.Unload event) {
        if (event.getLevel().isClientSide()) EmiLifecycleCoordinator.invalidate();
    }

    private static void onLoad(LevelEvent.Load event) {
        if (event.getLevel() instanceof ClientLevel level) EmiLifecycleCoordinator.worldLoaded(level);
    }

    private static void onTick(ClientTickEvent.Post event) {
        EmiLifecycleCoordinator.clientTick();
    }
}
