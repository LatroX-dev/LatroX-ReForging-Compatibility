package net.latrox.reforging.tutorial_emi;

import dev.emi.emi.api.EmiEntrypoint;
import dev.emi.emi.api.EmiPlugin;
import dev.emi.emi.api.EmiRegistry;
import dev.emi.emi.api.stack.EmiStack;
import dev.emi.emi.api.stack.EmiStackInteraction;
import net.minecraft.client.gui.screens.Screen;
import net.latrox.reforging.tutorial_emi.mixin.GuiBookAccessor;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import vazkii.patchouli.client.book.gui.GuiBook;

@EmiEntrypoint
public final class TutorialEmiPlugin implements EmiPlugin {
    private static final Identifier TUTORIAL = Identifier.parse("patchouli:reforging_tutorial");

    static ItemStack hoveredTutorialStack(Screen screen) {
        if (!(screen instanceof GuiBook gui) || !TUTORIAL.equals(gui.book.id)
                || !(screen instanceof GuiBookAccessor access)) return ItemStack.EMPTY;
        ItemStack hovered = access.reforging$getHoveredStack();
        return hovered == null ? ItemStack.EMPTY : hovered;
    }

    @Override
    public void register(EmiRegistry registry) {
        // EMI's class-specific provider lookup is exact-class, so use its public generic API
        // with an explicit GuiBook/book-id guard to include every page screen of this one book.
        registry.addGenericStackProvider((screen, mouseX, mouseY) -> {
            ItemStack hovered = hoveredTutorialStack(screen);
            if (hovered.isEmpty()) return EmiStackInteraction.EMPTY;
            // EMI handles configured recipe/use keys. Keep Patchouli's normal mouse/Shift-click
            // navigation by not claiming mouse clicks; never mutate the displayed ItemStack.
            return new EmiStackInteraction(EmiStack.of(hovered.copy()), null, false);
        });
    }
}
