package net.latrox.reforging.jemiextras.mixin;

import dev.emi.emi.jemi.impl.extras.JemiPlaceable;
import dev.emi.emi.jemi.impl.extras.JemiTextWidget;
import java.util.Collection;
import java.util.List;
import mezz.jei.api.gui.placement.HorizontalAlignment;
import mezz.jei.api.gui.placement.VerticalAlignment;
import mezz.jei.api.gui.widgets.IRecipeWidgetTooltipCallback;
import mezz.jei.api.gui.widgets.ITextWidget;
import net.latrox.reforging.jemiextras.JemiExtrasSupport;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.world.inventory.tooltip.TooltipComponent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/** Supplies the JEI 29.54 covariant ITextWidget methods missing from PF-EMI's JemiTextWidget. */
@Mixin(value = JemiTextWidget.class, remap = false)
abstract class JemiTextCompat extends JemiPlaceable<ITextWidget> implements ITextWidget, JemiExtrasSupport.TooltipCarrier {
    @Unique private IRecipeWidgetTooltipCallback reforging$tooltipCallback;

    protected JemiTextCompat(int width, int height) {
        super(width, height);
    }

    @Override
    public ITextWidget setPosition(int x, int y) {
        this.x = x;
        this.y = y;
        return this;
    }

    @Override
    public ITextWidget setPosition(
            int areaX,
            int areaY,
            int areaWidth,
            int areaHeight,
            HorizontalAlignment horizontalAlignment,
            VerticalAlignment verticalAlignment) {
        int posX = areaX + horizontalAlignment.getXPos(areaWidth, getWidth());
        int posY = areaY + verticalAlignment.getYPos(areaHeight, getHeight());
        return setPosition(posX, posY);
    }

    @Override
    public ITextWidget setTooltip(FormattedText text) {
        return setTooltip(builder -> builder.add(text));
    }

    @Override
    public ITextWidget setTooltip(Collection<? extends FormattedText> texts) {
        var copy = List.<FormattedText>copyOf(texts);
        return setTooltip(builder -> builder.addAll(copy));
    }

    @Override
    public ITextWidget setTooltip(TooltipComponent component) {
        return setTooltip(builder -> builder.add(component));
    }

    @Override
    public ITextWidget setTooltip(IRecipeWidgetTooltipCallback callback) {
        this.reforging$tooltipCallback = callback;
        return this;
    }

    @Override
    public void reforging$setTooltipCallback(IRecipeWidgetTooltipCallback callback) {
        this.reforging$tooltipCallback = callback;
    }

    @Override
    public IRecipeWidgetTooltipCallback reforging$getTooltipCallback() {
        return this.reforging$tooltipCallback;
    }
}
