package net.latrox.reforging.resourcecompat.mixin;

import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Supplementaries asks for the default canister's crafting remainder before server config loads. */
@Pseudo
@Mixin(targets = "com.direwolf20.justdirethings.common.items.FuelCanister", remap = false)
public abstract class EmptyFuelCanisterMixin {
    @Shadow(remap = false)
    public static int getFuelLevel(ItemStack stack) { throw new AssertionError(); }

    @Shadow(remap = false)
    public static void setFuelLevel(ItemStack stack, int level) { throw new AssertionError(); }

    @Inject(method = "decrementFuel(Lnet/minecraft/world/item/ItemStack;)V",
            at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private static void reforging$emptyCanister(ItemStack stack, CallbackInfo callback) {
        if (getFuelLevel(stack) != 0) return;
        // The configured minimum is at least 100. Preserve the final component write on the copy.
        setFuelLevel(stack, 0);
        callback.cancel();
    }
}
