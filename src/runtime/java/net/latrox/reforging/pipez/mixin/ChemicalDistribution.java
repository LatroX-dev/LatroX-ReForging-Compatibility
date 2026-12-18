package net.latrox.reforging.pipez.mixin;

import mekanism.api.chemical.Chemical;
import mekanism.api.chemical.ChemicalStack;
import mekanism.api.chemical.IChemicalHandler;
import net.latrox.reforging.pipez.ChemicalView;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets = "de.maxhenkel.pipez.blocks.tileentity.types.GasPipeType", remap = false)
abstract class ChemicalDistribution {
    @Redirect(
            method = {"insertEqually", "insertOrdered", "transfer"},
            at = @At(value = "NEW", target = "(Lmekanism/api/chemical/Chemical;J)Lmekanism/api/chemical/ChemicalStack;"),
            require = 3)
    private ChemicalStack reforgingPipez$stack(Chemical chemical, long amount) {
        return ChemicalView.stack(chemical, amount);
    }

    @Redirect(
            method = {"insertEqually", "insertOrdered", "transfer"},
            at = @At(value = "INVOKE", target = "Lmekanism/api/chemical/ChemicalStack;getAmount()J"),
            require = 5)
    private long reforgingPipez$amount(ChemicalStack stack) {
        return stack.amount();
    }

    @Inject(method = "transfer", at = @At("HEAD"), cancellable = true)
    private void reforgingPipez$move(
            IChemicalHandler source,
            IChemicalHandler target,
            ChemicalStack requested,
            CallbackInfoReturnable<ChemicalStack> result) {
        if (source instanceof ChemicalView from && target instanceof ChemicalView to) {
            result.setReturnValue(ChemicalView.move(from, to, requested));
        }
    }
}
