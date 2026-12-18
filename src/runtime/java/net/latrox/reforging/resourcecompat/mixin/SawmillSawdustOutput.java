package net.latrox.reforging.resourcecompat.mixin;

import me.jddev0.ep.recipe.SawmillRecipe;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStackTemplate;
import net.minecraft.world.item.crafting.Ingredient;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Directs Energized Power sawmill sawdust byproducts to canonical wood dust when ReSource Unified is active. */
@Mixin(value = SawmillRecipe.class, remap = false)
abstract class SawmillSawdustOutput {
    @Unique
    private static final Identifier REFORGING$WOOD_DUST = Identifier.fromNamespaceAndPath("resourceunified", "wood_dust");

    @Mutable @Shadow @Final private ItemStackTemplate secondaryOutput;

    @Inject(method = "<init>(Lnet/minecraft/world/item/ItemStackTemplate;Lnet/minecraft/world/item/crafting/Ingredient;I)V", at = @At("TAIL"))
    private void reforging$canonicalSawdust(ItemStackTemplate output, Ingredient input, int sawdustAmount, CallbackInfo ci) {
        if (sawdustAmount > 0 && secondaryOutput != null) {
            BuiltInRegistries.ITEM.get(REFORGING$WOOD_DUST)
                    .ifPresent(holder -> secondaryOutput = new ItemStackTemplate(holder, sawdustAmount));
        }
    }
}
