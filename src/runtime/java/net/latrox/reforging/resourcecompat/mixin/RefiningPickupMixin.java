package net.latrox.reforging.resourcecompat.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.latrox.reforging.resourcecompat.FtbicRefiningCompat;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Chainable pickup normalization for the 30 native FTBiC refining items carrying {@code ftbic:refining_material}.
 * Only applied when both {@code ftbic} and {@code resourceunified} are loaded.
 */
@Mixin(ItemEntity.class)
abstract class RefiningPickupMixin {
    @Shadow @Final private static EntityDataAccessor<ItemStack> DATA_ITEM;

    @WrapOperation(
            method = "playerTouch",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/entity/player/Inventory;add(Lnet/minecraft/world/item/ItemStack;)Z"))
    private boolean reforging$normalizeFtbicRefiningPickup(
            Inventory inventory,
            ItemStack groundStack,
            Operation<Boolean> insert) {
        ItemStack offered = FtbicRefiningCompat.convert(groundStack);
        if (offered == groundStack) {
            return insert.call(inventory, groundStack);
        }
        int before = offered.getCount();
        boolean accepted = insert.call(inventory, offered);
        int taken = before - offered.getCount();
        if (taken > 0) {
            int shrinkBy = Math.min(taken, groundStack.getCount());
            groundStack.shrink(shrinkBy);
            ItemEntity entity = (ItemEntity) (Object) this;
            if (!groundStack.isEmpty() && entity.getItem() == groundStack) {
                entity.getEntityData().set(DATA_ITEM, groundStack, true);
            }
        }
        return accepted;
    }
}
