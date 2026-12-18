package net.latrox.reforging.movingdisplays.mixin;

import java.util.List;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingRecipe;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Each base vehicle in one call walks the same storage options for the
 * same recipe. Its inner loop only reads those options via SimpleItemContent.copyOf.
 * Keep the list in a method-local slot, never on a recipe or a viewer. */
@Mixin(targets = "net.p3pp3rf1y.sophisticatedstorageinmotion.compat.recipeviewers.common.MovingStorageTierUpgradeRecipesMaker")
public class StorageVariants {
    @WrapOperation(method = "createDisplayRecipes", require = 1, allow = 1,
            at = @At(value = "INVOKE", target = "Lnet/p3pp3rf1y/sophisticatedstorageinmotion/compat/recipeviewers/common/MovingStorageTierUpgradeRecipesMaker;getStorageItems(Lnet/minecraft/world/item/crafting/CraftingRecipe;)Ljava/util/List;"))
    private static List<ItemStack> reforging$options(CraftingRecipe recipe, Operation<List<ItemStack>> original,
            @Share("reforging_options") LocalRef<List<ItemStack>> options) {
        var items = options.get();
        if (items == null) {
            items = original.call(recipe);
            options.set(items);
        }
        return items;
    }
}
