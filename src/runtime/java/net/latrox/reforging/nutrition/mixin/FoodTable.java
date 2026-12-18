package net.latrox.reforging.nutrition.mixin;

import com.chillpavz.dynamicnutrition.nutrition.NutritionTable;
import net.latrox.reforging.nutrition.FoodInventory;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Pseudo
@Mixin(targets = "com.chillpavz.dynamicnutrition.nutrition.NutritionTable", remap = false)
public abstract class FoodTable {
    @Redirect(method = "prewarm", at = @At(value = "INVOKE",
        target = "Lcom/chillpavz/dynamicnutrition/nutrition/NutritionTable;isEdible(Lnet/minecraft/world/item/Item;)Z"),
        remap = false, require = 1, allow = 1)
    private boolean reforging$inventory(Item item, ServerLevel level) {
        return FoodInventory.includes((NutritionTable)(Object)this, level, item);
    }
}
