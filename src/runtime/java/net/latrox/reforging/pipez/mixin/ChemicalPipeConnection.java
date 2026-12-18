package net.latrox.reforging.pipez.mixin;

import mekanism.common.capabilities.Capabilities;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets = {"de.maxhenkel.pipez.blocks.GasPipeBlock", "de.maxhenkel.pipez.blocks.UniversalPipeBlock"}, remap = false)
abstract class ChemicalPipeConnection {
    @Inject(method = "canConnectTo", at = @At("RETURN"), cancellable = true)
    private void reforgingPipez$chemicalNeighbor(
            Level level,
            BlockPos pos,
            Direction dir,
            CallbackInfoReturnable<Boolean> result) {
        if (!result.getReturnValueZ()
                && level.getCapability(Capabilities.CHEMICAL.block(), pos.relative(dir), dir.getOpposite()) != null) {
            result.setReturnValue(true);
        }
    }
}
