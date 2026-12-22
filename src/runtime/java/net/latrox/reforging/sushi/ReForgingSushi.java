// SPDX-License-Identifier: MIT
package net.latrox.reforging.sushi;

import com.buuz135.sushigocrafting.api.IFoodIngredient;
import com.buuz135.sushigocrafting.item.FoodItem;
import com.buuz135.sushigocrafting.proxy.SushiContent;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.food.FoodProperties;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.ModifyDefaultComponentsEvent;
import net.neoforged.neoforge.event.OnDatapackSyncEvent;
import java.util.List;

@Mod(ReForgingSushi.ID)
public final class ReForgingSushi {
    public static final String ID = "reforging_sushi_compat";
    public ReForgingSushi(IEventBus modBus, Dist dist) {
        modBus.addListener(ReForgingSushi::defaults);
        NeoForge.EVENT_BUS.addListener(ReForgingSushi::sync);
        if (dist == Dist.CLIENT) ClientRecipes.register();
    }
    private static void sync(OnDatapackSyncEvent event) {
        event.sendRecipes(SushiContent.RecipeTypes.CUTTING_BOARD.get(), SushiContent.RecipeTypes.FERMENTING_BARREL.get());
    }
    public static FoodProperties baseFood(List<IFoodIngredient> ingredients) {
        float modifier = FoodItem.getFoodModifierValue(0, 0);
        int hunger = (int)(ingredients.stream().mapToInt(IFoodIngredient::getHungerValue).sum() * modifier);
        float saturation = (ingredients.stream().mapToInt(IFoodIngredient::getSaturationValue).sum() * modifier) / (ingredients.size() + 2);
        return new FoodProperties.Builder().nutrition(hunger).saturationModifier(saturation).build();
    }
    private static void defaults(ModifyDefaultComponentsEvent event) {
        for (var item : BuiltInRegistries.ITEM) {
            if (item instanceof FoodItem food) {
                var value = baseFood(food.getIngredientList());
                event.modify(food, (builder, registries, itemType) -> builder.set(DataComponents.FOOD, value));
            }
        }
    }
}
