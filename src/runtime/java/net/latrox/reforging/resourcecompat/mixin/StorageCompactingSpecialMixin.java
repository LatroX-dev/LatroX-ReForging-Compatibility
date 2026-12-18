package net.latrox.reforging.resourcecompat.mixin;

import net.minecraft.world.item.ItemStackTemplate;
import net.minecraft.world.item.crafting.PlacementInfo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

/** A compacting drawer stores a bidirectional ratio. Its ordinary grid matches() is always false. */
@Pseudo
@Mixin(targets = "com.buuz135.functionalstorage.recipe.CustomCompactingRecipe", remap = false)
public abstract class StorageCompactingSpecialMixin {
    @Shadow(remap = false) public abstract ItemStackTemplate lowerTemplate();
    @Shadow(remap = false) public abstract ItemStackTemplate higherTemplate();
    @Shadow(remap = false) public abstract PlacementInfo placementInfo();

    @Unique
    public boolean isSpecial() {
        if (placementInfo() != PlacementInfo.NOT_PLACEABLE) return false;
        var low = lowerTemplate();
        var high = higherTemplate();
        return low != null && high != null && low.count() > high.count() && high.count() > 0
                && low.item().isBound() && high.item().isBound() && !low.item().equals(high.item())
                && !low.create().isEmpty() && !high.create().isEmpty();
    }
}
