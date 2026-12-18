package net.latrox.reforging.pipez.mixin;

import mekanism.api.chemical.Chemical;
import mekanism.api.chemical.ChemicalResource;
import net.minecraft.tags.TagKey;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(targets = "de.maxhenkel.pipez.utils.ChemicalTag", remap = false)
abstract class ChemicalFilterTag {
    @Redirect(
            method = "contains(Lmekanism/api/chemical/Chemical;)Z",
            at = @At(value = "INVOKE", target = "Lmekanism/api/chemical/Chemical;is(Lnet/minecraft/tags/TagKey;)Z"))
    private boolean reforgingPipez$matches(Chemical chemical, TagKey<Chemical> tag) {
        return ChemicalResource.of(chemical).typeHolder().is(tag);
    }
}
