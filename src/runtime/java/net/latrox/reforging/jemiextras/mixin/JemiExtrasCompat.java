package net.latrox.reforging.jemiextras.mixin;

import dev.emi.emi.jemi.impl.extras.JemiRecipeExtrasBuilder;
import dev.emi.emi.jemi.impl.extras.JemiTextWidget;
import dev.emi.emi.jemi.impl.extras.JemiWidgetBuilder;
import java.util.List;
import mezz.jei.api.gui.drawable.IDrawable;
import mezz.jei.api.gui.placement.IPlaceable;
import mezz.jei.api.gui.widgets.IDrawableWidget;
import mezz.jei.api.gui.widgets.IRecipeExtrasBuilder;
import mezz.jei.api.gui.widgets.ITextWidget;
import net.latrox.reforging.jemiextras.JemiExtrasSupport;
import net.minecraft.network.chat.FormattedText;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Supplies JEI 29.54 IRecipeExtrasBuilder widget factory methods and registers JemiTextWidget for drawing. */
@SuppressWarnings("removal")
@Mixin(value = JemiRecipeExtrasBuilder.class, remap = false)
abstract class JemiExtrasCompat implements IRecipeExtrasBuilder {
    @Shadow public List<JemiWidgetBuilder> widgets;
    @Shadow public abstract IPlaceable<?> addDrawable(IDrawable drawable);
    @Shadow public abstract IPlaceable<?> addRecipeArrow();
    @Shadow public abstract IPlaceable<?> addRecipePlusSign();
    @Shadow public abstract IPlaceable<?> addAnimatedRecipeArrow(int cookTime);
    @Shadow public abstract IPlaceable<?> addAnimatedRecipeFlame(int burnTime);

    @Inject(method = "addText(Ljava/util/List;II)Lmezz/jei/api/gui/widgets/ITextWidget;", at = @At("RETURN"))
    private void reforging$registerTextWidget(
            List<FormattedText> text,
            int maxWidth,
            int maxHeight,
            CallbackInfoReturnable<ITextWidget> cir) {
        if (cir.getReturnValue() instanceof JemiTextWidget textWidget) {
            widgets.add(JemiExtrasSupport.textBuilder(textWidget));
        }
    }

    @Override
    public IDrawableWidget addDrawableWidget(IDrawable drawable) {
        return JemiExtrasSupport.wrapDrawable(addDrawable(drawable));
    }

    @Override
    public IDrawableWidget addTooltipArea(int x, int y, int width, int height) {
        var builder = new JemiWidgetBuilder(width, height, (ignored, holder) -> {});
        builder.setPosition(x, y);
        widgets.add(builder);
        return JemiExtrasSupport.wrapDrawable(builder);
    }

    @Override
    public IDrawableWidget addRecipeArrowWidget() {
        return JemiExtrasSupport.wrapDrawable(addRecipeArrow());
    }

    @Override
    public IDrawableWidget addRecipePlusSignWidget() {
        return JemiExtrasSupport.wrapDrawable(addRecipePlusSign());
    }

    @Override
    public IDrawableWidget addAnimatedRecipeArrowWidget(int cookTime) {
        return JemiExtrasSupport.wrapDrawable(addAnimatedRecipeArrow(cookTime));
    }

    @Override
    public IDrawableWidget addAnimatedRecipeFlameWidget(int burnTime) {
        return JemiExtrasSupport.wrapDrawable(addAnimatedRecipeFlame(burnTime));
    }
}
