package net.latrox.reforging.harvestband.mixin;

import java.util.Map;
import java.util.UUID;
import net.latrox.reforging.harvestband.HarvestBandCompat;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Delegates Forsaken Relics' Harvest Goddess Band {@code tick} and {@code growth}
 * pulses to {@link HarvestBandCompat} so modded crops, right-click-harvestable
 * plants, fruit leaves, trellises, canes, and Verdant Growth work cleanly without
 * modifying the original third-party archive.
 */
@Pseudo
@Mixin(targets = "com.forsakenrelics.HarvestBandItem", remap = false)
public abstract class HarvestBandItemMixin {
    @Shadow(remap = false)
    private static Map<UUID, Integer> LAST_TICK;

    @Shadow(remap = false)
    private void growth(ServerPlayer player, ItemStack stack, int radius) {}

    @Inject(
            method = "tick(Lnet/minecraft/server/level/ServerPlayer;Lnet/minecraft/world/item/ItemStack;Z)V",
            at = @At("HEAD"),
            cancellable = true,
            require = 1,
            remap = false
    )
    private void reforging$tick(ServerPlayer player, ItemStack stack, boolean now, CallbackInfo ci) {
        int growthRadius = HarvestBandCompat.runTick(this, LAST_TICK, player, stack, now);
        if (growthRadius != HarvestBandCompat.UNHANDLED) {
            if (growthRadius >= 0) {
                this.growth(player, stack, growthRadius);
            }
            ci.cancel();
        }
    }

    @Inject(
            method = "growth(Lnet/minecraft/server/level/ServerPlayer;Lnet/minecraft/world/item/ItemStack;I)V",
            at = @At("HEAD"),
            cancellable = true,
            require = 1,
            remap = false
    )
    private void reforging$growth(ServerPlayer player, ItemStack stack, int radius, CallbackInfo ci) {
        if (HarvestBandCompat.runGrowth(this, player, stack, radius)) {
            ci.cancel();
        }
    }
}
