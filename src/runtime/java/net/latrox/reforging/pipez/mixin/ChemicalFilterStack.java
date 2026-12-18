package net.latrox.reforging.pipez.mixin;

import de.maxhenkel.pipez.corelib.helpers.AbstractStack;
import mekanism.api.chemical.Chemical;
import mekanism.api.chemical.ChemicalStack;
import mekanism.client.render.MekanismRenderer;
import net.latrox.reforging.pipez.ChemicalView;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "de.maxhenkel.pipez.utils.WrappedGasStack", remap = false)
abstract class ChemicalFilterStack extends AbstractStack<ChemicalStack> {
    protected ChemicalFilterStack(ChemicalStack stack) {
        super(stack);
    }

    @Inject(method = "render", at = @At("HEAD"))
    private void reforgingPipez$render(GuiGraphicsExtractor graphics, int x, int y, CallbackInfo info) {
        if (!stack.isEmpty()) {
            var sprite = MekanismRenderer.getChemicalTexture(stack.typeHolder());
            graphics.blitSprite(RenderPipelines.GUI_TEXTURED, sprite, x, y, 16, 16, 0xFF000000 | stack.getChemical().getTint());
        }
    }

    @Redirect(
            method = "dummyStack",
            at = @At(value = "NEW", target = "(Lmekanism/api/chemical/Chemical;J)Lmekanism/api/chemical/ChemicalStack;"))
    private static ChemicalStack reforgingPipez$stack(Chemical chemical, long amount) {
        return ChemicalView.stack(chemical, amount);
    }
}
