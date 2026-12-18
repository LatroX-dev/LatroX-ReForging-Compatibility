package net.latrox.reforging.traderleave.mixin;

import net.minecraft.world.inventory.MerchantMenu;
import net.minecraft.world.item.trading.Merchant;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Obtain the actual server-side trading partner, including when another trader stands closer. */
@Mixin(MerchantMenu.class)
public interface MerchantMenuAccess {
    @Accessor(value = "trader", remap = false)
    Merchant reforging$getLeaveMerchant();
}
