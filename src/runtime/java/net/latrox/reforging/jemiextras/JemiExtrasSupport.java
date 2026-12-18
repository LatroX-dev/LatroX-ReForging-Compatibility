package net.latrox.reforging.jemiextras;

import dev.emi.emi.api.widget.WidgetHolder;
import dev.emi.emi.jemi.impl.JemiTooltipBuilder;
import dev.emi.emi.jemi.impl.extras.JemiTextWidget;
import dev.emi.emi.jemi.impl.extras.JemiWidgetBuilder;
import java.util.Collection;
import java.util.List;
import mezz.jei.api.gui.placement.HorizontalAlignment;
import mezz.jei.api.gui.placement.IPlaceable;
import mezz.jei.api.gui.placement.VerticalAlignment;
import mezz.jei.api.gui.widgets.IDrawableWidget;
import mezz.jei.api.gui.widgets.IRecipeWidgetTooltipCallback;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.inventory.tooltip.TooltipComponent;

/** Bridges JEI 29.54 recipe-extras widget builders onto PF-EMI's JemiWidgetBuilder and JemiTextWidget. */
public final class JemiExtrasSupport {
    private JemiExtrasSupport() {}

    public interface TooltipCarrier {
        void reforging$setTooltipCallback(IRecipeWidgetTooltipCallback callback);
        IRecipeWidgetTooltipCallback reforging$getTooltipCallback();
    }

    public static IDrawableWidget wrapDrawable(IPlaceable<?> placeable) {
        return new DrawableAdapter((JemiWidgetBuilder) placeable);
    }

    public static JemiWidgetBuilder textBuilder(JemiTextWidget widget) {
        return new JemiWidgetBuilder(widget.width, widget.height, (ignored, holder) -> renderText(widget, holder));
    }

    private static void renderText(JemiTextWidget widget, WidgetHolder holder) {
        var font = Minecraft.getInstance().font;
        if (font == null || widget.text == null) return;
        int lineHeight = font.lineHeight + Math.max(0, widget.spacing);
        var lines = widget.text.stream()
                .flatMap(entry -> font.split(entry, Math.max(1, widget.width)).stream())
                .toList();
        int totalHeight = lines.isEmpty() ? 0 : lines.size() * lineHeight - Math.max(0, widget.spacing);
        int startY = widget.y + (widget.vertical == null ? 0 : widget.vertical.getYPos(widget.height, totalHeight));
        int y = startY;
        for (FormattedCharSequence line : lines) {
            int lineWidth = font.width(line);
            int x = widget.x + (widget.horizontal == null ? 0 : widget.horizontal.getXPos(widget.width, lineWidth));
            holder.addText(line, x, y, widget.color, widget.shadow);
            y += lineHeight;
        }
        if (widget instanceof TooltipCarrier carrier) {
            attachTooltip(holder, carrier.reforging$getTooltipCallback(), widget.x, widget.y, widget.width, widget.height);
        }
    }

    private static void attachTooltip(
            WidgetHolder holder,
            IRecipeWidgetTooltipCallback callback,
            int x,
            int y,
            int width,
            int height) {
        if (callback == null || width <= 0 || height <= 0) return;
        holder.addTooltip((mx, my) -> buildTooltip(callback), x, y, width, height);
    }

    private static List<ClientTooltipComponent> buildTooltip(IRecipeWidgetTooltipCallback callback) {
        var builder = new JemiTooltipBuilder();
        callback.onTooltip(builder);
        return builder.tooltip;
    }

    private static final class DrawableAdapter implements IDrawableWidget {
        private final JemiWidgetBuilder delegate;
        private IRecipeWidgetTooltipCallback tooltipCallback;

        DrawableAdapter(JemiWidgetBuilder delegate) {
            this.delegate = delegate;
            var original = delegate.constructor;
            delegate.constructor = (builder, holder) -> {
                if (original != null) original.accept(builder, holder);
                attachTooltip(holder, tooltipCallback, builder.x, builder.y, builder.width, builder.height);
            };
        }

        @Override
        public IDrawableWidget setPosition(int x, int y) {
            delegate.setPosition(x, y);
            return this;
        }

        @Override
        public IDrawableWidget setPosition(
                int areaX,
                int areaY,
                int areaWidth,
                int areaHeight,
                HorizontalAlignment horizontalAlignment,
                VerticalAlignment verticalAlignment) {
            int x = areaX + horizontalAlignment.getXPos(areaWidth, getWidth());
            int y = areaY + verticalAlignment.getYPos(areaHeight, getHeight());
            return setPosition(x, y);
        }

        @Override public int getWidth() { return delegate.getWidth(); }
        @Override public int getHeight() { return delegate.getHeight(); }

        @Override
        public IDrawableWidget setTooltip(FormattedText text) {
            return setTooltip(builder -> builder.add(text));
        }

        @Override
        public IDrawableWidget setTooltip(Collection<? extends FormattedText> texts) {
            var copy = List.<FormattedText>copyOf(texts);
            return setTooltip(builder -> builder.addAll(copy));
        }

        @Override
        public IDrawableWidget setTooltip(TooltipComponent component) {
            return setTooltip(builder -> builder.add(component));
        }

        @Override
        public IDrawableWidget setTooltip(IRecipeWidgetTooltipCallback callback) {
            this.tooltipCallback = callback;
            return this;
        }
    }
}
