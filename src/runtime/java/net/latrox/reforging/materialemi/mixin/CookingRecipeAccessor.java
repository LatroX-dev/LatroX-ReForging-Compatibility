package net.latrox.reforging.materialemi.mixin;

import dev.emi.emi.recipe.EmiCookingRecipe;
import net.minecraft.world.item.crafting.AbstractCookingRecipe;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Read-only view of native cooking costs not exposed by the generic EMI recipe interface. */
@Mixin(value = EmiCookingRecipe.class, remap = false)
public interface CookingRecipeAccessor {
    @Accessor("recipe")
    AbstractCookingRecipe reforging$getCookingRecipe();

    @Accessor("fuelMultiplier")
    int reforging$getFuelMultiplier();

    @Accessor("infiniBurn")
    boolean reforging$isInfiniteBurn();
}
