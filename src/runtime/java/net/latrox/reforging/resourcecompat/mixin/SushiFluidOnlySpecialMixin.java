package net.latrox.reforging.resourcecompat.mixin;

import java.util.Optional;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.PlacementInfo;
import net.neoforged.neoforge.fluids.FluidStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

/** Only a tank-only recipe has no grid slot. Keep item recipes on the normal placement path. */
@Pseudo
@Mixin(targets = "com.buuz135.sushigocrafting.recipe.FermentingBarrelRecipe", remap = false)
public abstract class SushiFluidOnlySpecialMixin {
    @Shadow(remap = false) public abstract Optional<Ingredient> getInput();
    @Shadow(remap = false) public abstract FluidStack getFluid();
    @Shadow(remap = false) public abstract ItemStack getOutput();
    @Shadow(remap = false) public abstract PlacementInfo placementInfo();

    @Unique
    public boolean isSpecial() {
        if (getInput().isPresent() || placementInfo() != PlacementInfo.NOT_PLACEABLE) return false;
        var fluid = getFluid();
        var result = getOutput();
        return fluid != null && !fluid.isEmpty() && result != null && !result.isEmpty();
    }
}
