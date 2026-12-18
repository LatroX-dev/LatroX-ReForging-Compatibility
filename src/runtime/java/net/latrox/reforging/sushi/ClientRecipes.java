// SPDX-License-Identifier: MIT
// Copyright (c) 2026 LatroX
package net.latrox.reforging.sushi;

import com.buuz135.sushigocrafting.proxy.SushiContent;
import net.minecraft.world.item.crafting.RecipeMap;
import net.neoforged.neoforge.client.event.RecipesReceivedEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.common.NeoForge;
import java.util.List;

/** Client cache backed by NeoForge's standard server recipe sync on join and reload. */
public final class ClientRecipes {
    private static volatile RecipeMap recipes = RecipeMap.create(List.of());
    private ClientRecipes() {}

    public static RecipeMap recipes() { return recipes; }

    public static void register() {
        // JEI's native StartEventObserver runs at LOWEST and rebuilds after this cache is ready.
        NeoForge.EVENT_BUS.addListener(net.neoforged.bus.api.EventPriority.HIGH, RecipesReceivedEvent.class, ClientRecipes::received);
        NeoForge.EVENT_BUS.addListener(ClientRecipes::loggedOut);
    }

    private static void received(RecipesReceivedEvent event) {
        if (!event.getRecipeTypes().contains(SushiContent.RecipeTypes.CUTTING_BOARD.get())
                && !event.getRecipeTypes().contains(SushiContent.RecipeTypes.FERMENTING_BARREL.get())) return;
        recipes = event.getRecipeMap();
    }

    private static void loggedOut(ClientPlayerNetworkEvent.LoggingOut event) {
        recipes = RecipeMap.create(List.of());
    }
}
