package net.latrox.reforging.tutorial_emi.mixin;

import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import vazkii.patchouli.client.book.gui.GuiBook;

/** Read-only access to the same hover stack used by Patchouli's native tooltip and JEI hook. */
@Mixin(value = GuiBook.class, remap = false)
public interface GuiBookAccessor {
    @Accessor("tooltipStack")
    ItemStack reforging$getHoveredStack();
}
