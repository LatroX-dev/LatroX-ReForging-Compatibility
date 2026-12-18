// SPDX-License-Identifier: MIT
// Adapted selected methods: Sushi Go Crafting by Buuz135, Copyright (c) 2018.
// ReForging integration Copyright (c) 2026 LatroX. See THIRD_PARTY_NOTICES.txt.
package net.latrox.reforging.sushi.mixin;

import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import net.latrox.reforging.sushi.FoodCompat;
import com.buuz135.sushigocrafting.item.AmountItem;
import com.buuz135.sushigocrafting.proxy.SushiContent;
import com.hrznstudio.titanium.annotation.Save;
import com.hrznstudio.titanium.block.tile.ActiveTile;
import com.hrznstudio.titanium.component.fluid.FluidTankComponent;
import com.hrznstudio.titanium.component.inventory.InventoryComponent;
import com.hrznstudio.titanium.component.progress.ProgressBarComponent;
import com.hrznstudio.titanium.util.TagUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.transfer.fluid.FluidResource;
import net.neoforged.neoforge.transfer.transaction.Transaction;
import com.buuz135.sushigocrafting.tile.machinery.RiceCookerTile;

@Mixin(value = RiceCookerTile.class, remap = false)
public abstract class RiceCookerMixin {

    @Shadow @Final private InventoryComponent<RiceCookerTile> input;
    @Shadow @Final private InventoryComponent<RiceCookerTile> fuel;
    @Shadow private InventoryComponent<RiceCookerTile> output;
    @Shadow private FluidTankComponent<RiceCookerTile> water;
    @Shadow private double burnTime;
    @Shadow private int getSlotsFilled() { throw new AssertionError(); }
    @Inject(method = "canStart", at = @At("HEAD"), cancellable = true, require = 1)
    private void reforging$startHook(CallbackInfoReturnable<Boolean> cir) { cir.setReturnValue(reforging$canStart()); }
    @Redirect(method = "lambda$new$3", at = @At(value = "INVOKE", target = "Lcom/hrznstudio/titanium/component/inventory/InventoryComponent;setStackInSlot(ILnet/minecraft/world/item/ItemStack;)V"), require = 2, expect = 2)
    private void reforging$materializeQuality(InventoryComponent<?> inventory, int slot, ItemStack stack) {
        if (inventory == this.output) FoodCompat.minimumQuality(stack, this.input);
        inventory.setStackInSlot(slot, stack);
    }
    @Unique
    private boolean reforging$canStart() {
        if (burnTime < 1 && !this.fuel.getStackInSlot(0).isEmpty()) {
            this.burnTime += this.fuel.getStackInSlot(0).getBurnTime(RecipeType.SMELTING, ((RiceCookerTile)(Object)this).getLevel().fuelValues()) / 200D;
            var stack = this.fuel.getStackInSlot(0);
            var remainder = stack.getCraftingRemainder();
            if (remainder != null) {
                this.fuel.setStackInSlot(0, remainder.create());
            } else {
                stack.shrink(1);
                this.fuel.setStackInSlot(0, stack);
            }
            ((RiceCookerTile)(Object)this).setChanged();
        }
        return burnTime > 0 && getSlotsFilled() > 0 && this.output.getStackInSlot(0).isEmpty() && this.water.getFluidAmount() >= 1000;
    }
}
