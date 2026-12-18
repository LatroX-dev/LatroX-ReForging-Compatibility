package net.latrox.reforging.jemiextras.mixin;

import dev.emi.emi.jemi.impl.extras.JemiScrollGridWidget;
import java.util.List;
import mezz.jei.api.gui.ingredient.IRecipeSlotDrawable;
import mezz.jei.api.gui.placement.HorizontalAlignment;
import mezz.jei.api.gui.placement.VerticalAlignment;
import mezz.jei.api.gui.widgets.IScrollGridWidget;
import mezz.jei.api.gui.widgets.ScrollbarVisibility;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/** Supplies the JEI 29.54 IScrollGridWidget methods missing from PF-EMI's JemiScrollGridWidget. */
@Mixin(value = JemiScrollGridWidget.class, remap = false)
abstract class JemiScrollGridCompat implements IScrollGridWidget {
    @Shadow public List<IRecipeSlotDrawable> slots;
    @Shadow private void layoutSlots() {}
    @Shadow public abstract IScrollGridWidget setPosition(int x, int y);
    @Shadow public abstract int getWidth();
    @Shadow public abstract int getHeight();

    @Override
    public IScrollGridWidget setPosition(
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
    public IScrollGridWidget setSlots(List<IRecipeSlotDrawable> slots) {
        this.slots = slots;
        layoutSlots();
        return this;
    }

    @Override
    public IScrollGridWidget setScrollbarVisibility(ScrollbarVisibility scrollbarVisibility) {
        return this;
    }
}
