package net.latrox.reforging.nutrition.mixin;

import com.chillpavz.dynamicnutrition.DynamicNutrition;
import com.mojang.brigadier.context.CommandContext;
import net.latrox.reforging.nutrition.FoodInventory;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.world.item.Item;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Pseudo
@Mixin(targets = "com.chillpavz.dynamicnutrition.command.NutritionCommands", remap = false)
public abstract class FoodCommands {
    @Redirect(method = {"export", "unassigned"}, at = @At(value = "INVOKE",
        target = "Lcom/chillpavz/dynamicnutrition/nutrition/NutritionTable;isEdible(Lnet/minecraft/world/item/Item;)Z"),
        remap = false, require = 2, allow = 2)
    private static boolean reforging$inventory(Item item, CommandContext<CommandSourceStack> context) {
        return FoodInventory.includes(DynamicNutrition.table(), context.getSource().getLevel(), item);
    }
}
