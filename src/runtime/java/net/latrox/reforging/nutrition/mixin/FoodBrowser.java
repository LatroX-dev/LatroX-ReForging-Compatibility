package net.latrox.reforging.nutrition.mixin;

import com.chillpavz.dynamicnutrition.DynamicNutrition;
import net.latrox.reforging.nutrition.FoodInventory;
import net.minecraft.world.item.Item;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Pseudo
@Mixin(targets = "com.chillpavz.dynamicnutrition.client.FoodFinder", remap = false)
public abstract class FoodBrowser {
    @Redirect(method = "rebuildBrowserIfStale", at = @At(value = "INVOKE",
        target = "Lcom/chillpavz/dynamicnutrition/nutrition/NutritionTable;isEdible(Lnet/minecraft/world/item/Item;)Z"),
        remap = false, require = 1, allow = 1)
    private boolean reforging$inventory(Item item) {
        return FoodInventory.includes(DynamicNutrition.table(), null, item);
    }
}
