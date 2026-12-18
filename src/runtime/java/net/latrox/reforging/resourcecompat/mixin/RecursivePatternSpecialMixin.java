package net.latrox.reforging.resourcecompat.mixin;

import net.minecraft.world.item.crafting.PlacementInfo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

/**
 * The same recipe sets or clears a flag on the player's encoded pattern. Both the
 * required slots and the output components depend on that pattern. Keep its custom JEI view.
 */
@Pseudo
@Mixin(targets = "com.lumengrid.recursiveae2patternprovider.recipe.RecursivePatternRecipe", remap = false)
public abstract class RecursivePatternSpecialMixin {
    @Shadow(remap = false) public abstract PlacementInfo placementInfo();

    @Unique
    public boolean isSpecial() {
        return placementInfo() == PlacementInfo.NOT_PLACEABLE;
    }
}
