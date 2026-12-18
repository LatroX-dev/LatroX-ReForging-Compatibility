package net.latrox.reforging.resourcecompat.mixin;

import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.PlacementInfo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** EssenceTransformInput exposes one item slot. Essence cost remains a separate check in matches(). */
@Pseudo
@Mixin(targets = "com.stal111.forbidden_arcanus.common.item.crafting.EssenceTransformRecipe", remap = false)
public abstract class EssenceTransformPlacementMixin {
    @Shadow(remap = false)
    public abstract Ingredient input();

    @Inject(method = "placementInfo()Lnet/minecraft/world/item/crafting/PlacementInfo;",
            at = @At("RETURN"), cancellable = true, require = 0, remap = false)
    private void reforging$describeItemSlot(CallbackInfoReturnable<PlacementInfo> callback) {
        if (callback.getReturnValue() != PlacementInfo.NOT_PLACEABLE) return;
        Ingredient ingredient = input();
        if (ingredient != null) callback.setReturnValue(PlacementInfo.create(ingredient));
    }
}
