package net.latrox.reforging.optional.mixin;

import cy.jdkdigital.productivebees.common.crafting.ingredient.BeeIngredient;
import cy.jdkdigital.productivebees.util.BeeCreator;
import java.util.Map;
import net.latrox.reforging.optional.OptionalSources;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Pseudo
@Mixin(targets = "cy.jdkdigital.productivebees.client.helper.RecipeHelper", remap = false)
abstract class IncubationSources {
    @ModifyVariable(method = "getRecipes(Ljava/util/Map;)Ljava/util/List;", at = @At("HEAD"),
            argsOnly = true, remap = false)
    private static Map<String, BeeIngredient> reforging$incubatable(Map<String, BeeIngredient> bees) {
        if (Minecraft.getInstance().level == null) return bees;
        BeeIngredient candidate = bees.get(OptionalSources.POSSESSED_BEE);
        if (candidate == null) return bees;
        var type = candidate.getBeeType();
        if (!OptionalSources.POSSESSED_BEE.equals(type.toString())) return bees;
        // Re-evaluate the live egg on every reload, including configurable bees supplied by data packs.
        return OptionalSources.incubatable(bees, type.toString(), !BeeCreator.getSpawnEgg(type).isEmpty());
    }
}
