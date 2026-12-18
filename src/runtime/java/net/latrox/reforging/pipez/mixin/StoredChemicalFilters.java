package net.latrox.reforging.pipez.mixin;

import de.maxhenkel.pipez.corelib.tag.Tag;
import mekanism.api.chemical.Chemical;
import net.latrox.reforging.pipez.ChemicalTargets;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets = "de.maxhenkel.pipez.GasFilter", remap = false)
abstract class StoredChemicalFilters {
    @Inject(method = {"lambda$static$1", "lambda$static$3"}, at = @At("HEAD"), cancellable = true, require = 2)
    private static void reforgingPipez$decode(@Coerce Object data, CallbackInfoReturnable<Tag<Chemical>> result) {
        var stored = (StoredTargetFields) data;
        result.setReturnValue(ChemicalTargets.named(stored.reforgingPipez$single(), stored.reforgingPipez$id()));
    }
}
