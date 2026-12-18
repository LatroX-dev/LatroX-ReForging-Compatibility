package net.latrox.reforging.qualityfood.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import de.cadentem.quality_food.util.Utils;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.items.ItemStackHandler;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vectorwing.farmersdelight.common.block.entity.CookingPotBlockEntity;

/**
 * Materialize cooking quality before a serving becomes an inventory resource.
 * The26.1.2 transfer API observes components before extract(), which only returns
 * a count. Applying quality after extraction would lose it and break rollback.
 *
 * This replaces the old menu/result-slot hooks. Queue entries are consumed once,
 * at serving time; no transaction or inventory preview mutates cooking quality.
 */
@Mixin(value = CookingPotBlockEntity.class, remap = false)
public abstract class CookingPotPortionMixin {
    @Shadow @Final private ItemStackHandler inventory;

    /** Keep each completed output batch separate from later ingredient quality. */
    @Inject(method = {"moveMealToOutput()V", "useStoredContainersOnMeal()V"},
            at = @At("HEAD"), cancellable = true)
    private void quality_food$keepCompletedBatch(final CallbackInfo callback) {
        if (!inventory.getStackInSlot(CookingPotBlockEntity.OUTPUT_SLOT).isEmpty()) {
            callback.cancel();
        }
    }

    /** Applies equally to manual collection, hoppers, pipes and aborted transfers. */
    @ModifyArg(method = {"moveMealToOutput()V", "useStoredContainersOnMeal()V"},
            at = @At(value = "INVOKE", target = "Lnet/neoforged/neoforge/items/ItemStackHandler;setStackInSlot(ILnet/minecraft/world/item/ItemStack;)V", ordinal = 0),
            index = 1)
    private ItemStack quality_food$finishOutputBatch(final ItemStack serving) {
        return quality_food$finishServing(serving);
    }

    /** Cover taking a serving directly with a held bowl instead of the menu. */
    @ModifyReturnValue(method = "useHeldItemOnMeal(Lnet/minecraft/world/item/ItemStack;)Lnet/minecraft/world/item/ItemStack;",
            at = @At("RETURN"))
    private ItemStack quality_food$finishHeldServing(final ItemStack serving) {
        return quality_food$finishServing(serving);
    }

    private ItemStack quality_food$finishServing(final ItemStack serving) {
        final CookingPotBlockEntity pot = (CookingPotBlockEntity) (Object) this;
        if (!serving.isEmpty() && pot.getLevel() != null && !pot.getLevel().isClientSide()) {
            Utils.useQuality(pot, serving, null);
        }
        return serving;
    }
}
