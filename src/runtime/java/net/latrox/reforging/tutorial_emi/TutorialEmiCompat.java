package net.latrox.reforging.tutorial_emi;

import dev.emi.emi.api.EmiApi;
import dev.emi.emi.api.stack.EmiStack;
import dev.emi.emi.config.EmiConfig;
import dev.emi.emi.runtime.EmiHistory;
import dev.emi.emi.screen.RecipeScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.common.NeoForge;

/** Client-only integration; no gameplay objects or networking. */
@Mod(value = "reforging_tutorial_emi", dist = Dist.CLIENT)
public final class TutorialEmiCompat {
    public TutorialEmiCompat() {
        NeoForge.EVENT_BUS.addListener(TutorialEmiCompat::onKeyPressed);
    }

    private static void onKeyPressed(ScreenEvent.KeyPressed.Pre event) {
        ItemStack hovered = TutorialEmiPlugin.hoveredTutorialStack(event.getScreen());
        if (hovered.isEmpty()) return;
        // SEMI's normal KeyboardMixin handles container screens only. GuiBook is not one.
        // Use its configured binds (including modifiers/scancodes) and public lookup API.
        if (EmiConfig.viewRecipes.matchesKey(event.getKeyCode(), event.getScanCode())) {
            EmiApi.displayRecipes(EmiStack.of(hovered.copy()));
            restoreBookHistory(event.getScreen());
            event.setCanceled(true);
        } else if (EmiConfig.viewUses.matchesKey(event.getKeyCode(), event.getScanCode())) {
            EmiApi.displayUses(EmiStack.of(hovered.copy()));
            restoreBookHistory(event.getScreen());
            event.setCanceled(true);
        }
    }

    private static void restoreBookHistory(Screen origin) {
        // SEMI creates an inventory parent for a lookup opened outside a container.
        // Its native close/back path already supports any Screen through EmiHistory.
        // Replace only this newly created lookup's history with the exact book page.
        if (Minecraft.getInstance().screen instanceof RecipeScreen) {
            EmiHistory.clear();
            EmiHistory.push(origin);
        }
    }
}
