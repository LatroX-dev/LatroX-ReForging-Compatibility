package net.latrox.reforging.resourcecompat.mixin;

import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.PlacementInfo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Expose the same single item slot used by the cutting board and its JEI category. */
@Pseudo
@Mixin(targets = "com.buuz135.sushigocrafting.recipe.CuttingBoardRecipe", remap = false)
public abstract class SushiCuttingPlacementMixin {
    @Shadow(remap = false)
    public abstract Ingredient getInput();

    @Inject(method = "placementInfo()Lnet/minecraft/world/item/crafting/PlacementInfo;",
            at = @At("RETURN"), cancellable = true, require = 0, remap = false)
    private void reforging$describeItemSlot(CallbackInfoReturnable<PlacementInfo> callback) {
        if (callback.getReturnValue() != PlacementInfo.NOT_PLACEABLE) return;
        Ingredient ingredient = getInput();
        if (ingredient != null) callback.setReturnValue(PlacementInfo.create(ingredient));
    }
}
