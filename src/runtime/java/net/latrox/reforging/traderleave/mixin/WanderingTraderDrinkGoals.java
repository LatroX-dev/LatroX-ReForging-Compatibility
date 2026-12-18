package net.latrox.reforging.traderleave.mixin;

import net.latrox.reforging.traderleave.TraderLeaveGuard;
import net.minecraft.world.entity.npc.wanderingtrader.WanderingTrader;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Let the departure animation finish before the trader considers its own night potion or daytime milk. */
@Mixin(WanderingTrader.class)
abstract class WanderingTraderDrinkGoals {
    @Inject(method = {
        "lambda$registerGoals$0(Lnet/minecraft/world/entity/npc/wanderingtrader/WanderingTrader;)Z",
        "lambda$registerGoals$1(Lnet/minecraft/world/entity/npc/wanderingtrader/WanderingTrader;)Z"
    }, at = @At("HEAD"), cancellable = true, require = 2, allow = 2, remap = false)
    private void reforging$waitForDepartureDrink(WanderingTrader trader, CallbackInfoReturnable<Boolean> result) {
        if (TraderLeaveGuard.isDepartureDrinkPending(trader)) result.setReturnValue(false);
    }
}
