package net.latrox.reforging.resourcecompat.mixin;

import com.stal111.forbidden_arcanus.common.block.entity.clibano.material.MoltenMaterial;
import java.util.List;
import net.minecraft.world.item.ItemStackTemplate;
import net.minecraft.world.item.crafting.PlacementInfo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

/** A Clibano reads molten material quantities from its reservoir, with no item grid to fill. */
@Pseudo
@Mixin(targets = "com.stal111.forbidden_arcanus.common.item.crafting.ClibanoAlloyingRecipe", remap = false)
public abstract class ClibanoAlloyingSpecialMixin {
    @Shadow(remap = false) public abstract List<MoltenMaterial> requiredMaterials();
    @Shadow(remap = false) public abstract ItemStackTemplate result();
    @Shadow(remap = false) public abstract int duration();
    @Shadow(remap = false) public abstract PlacementInfo placementInfo();

    @Unique
    public boolean isSpecial() {
        if (placementInfo() != PlacementInfo.NOT_PLACEABLE || duration() <= 0) return false;
        var materials = requiredMaterials();
        if (materials == null || materials.isEmpty()) return false;
        for (var material : materials) {
            if (material == null || material.amount() <= 0 || !material.type().isBound()
                    || material.amount() > material.type().value().maxAmount()) return false;
        }
        var output = result();
        return output != null && output.count() > 0 && output.item().isBound() && !output.create().isEmpty();
    }
}
