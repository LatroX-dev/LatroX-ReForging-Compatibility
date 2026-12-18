package net.latrox.reforging.clientedge;

import java.lang.reflect.Method;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

/**
 * Bytecode template injected into {@code dev.emi.emi.jemi.impl.JemiRecipeSlot} by
 * {@link EmbersRecipeTooltipFixProvider}.
 *
 * <p>PF-EMI's {@code JemiRecipeSlot.getTooltip()} returns an empty list, which prevents
 * Embers Questing's embedded JEI recipe widgets from showing item tooltips on hover.
 * This template resolves the slot's displayed {@link ItemStack} via standard JEI interface
 * methods and returns Minecraft's standard {@link Screen#getTooltipFromItem} list.
 * Uses zero {@code invokedynamic} sites and zero direct EMI/JEI class references.
 */
final class EmbersRecipeTooltipFixTemplate {
    private EmbersRecipeTooltipFixTemplate() {}

    static List<Component> buildTooltip(Object slot) {
        if (slot == null) {
            return Collections.emptyList();
        }
        try {
            ItemStack stack = ItemStack.EMPTY;
            Class<?> cls = slot.getClass();
            try {
                Method getStack = cls.getMethod("getDisplayedItemStack");
                Object opt = getStack.invoke(slot);
                if (opt instanceof Optional) {
                    Object val = ((Optional<?>) opt).orElse(null);
                    if (val instanceof ItemStack) {
                        stack = (ItemStack) val;
                    }
                }
            } catch (Throwable ignored) {
            }
            if (stack.isEmpty()) {
                try {
                    Method getDisp = cls.getMethod("getDisplayedIngredient");
                    Object opt = getDisp.invoke(slot);
                    if (opt instanceof Optional) {
                        Object typed = ((Optional<?>) opt).orElse(null);
                        if (typed != null) {
                            Method getIng = typed.getClass().getMethod("getIngredient");
                            Object ing = getIng.invoke(typed);
                            if (ing instanceof ItemStack) {
                                stack = (ItemStack) ing;
                            }
                        }
                    }
                } catch (Throwable ignored) {
                }
            }
            if (stack.isEmpty()) {
                return Collections.emptyList();
            }
            Minecraft mc = Minecraft.getInstance();
            if (mc == null) {
                return Collections.singletonList(stack.getHoverName());
            }
            List<Component> lines = Screen.getTooltipFromItem(mc, stack);
            if (lines == null || lines.isEmpty()) {
                return Collections.singletonList(stack.getHoverName());
            }
            return lines;
        } catch (Throwable ignored) {
            return Collections.emptyList();
        }
    }
}
