package net.latrox.reforging.resourcecompat.mixin;

import java.util.Map;
import net.minecraft.core.HolderSet;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;
import net.neoforged.neoforge.common.conditions.ICondition;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** FTBIC's automatic discovery expects raw metals. Common raw-material tags also contain dye
 * sources and non-metallic minerals. Leave explicit profiles and actual ingot chains untouched. */
@Pseudo
@Mixin(targets = "dev.ftb.mods.ftbic.material.RefiningRecipeGenerator", remap = false)
public abstract class FtbicRawMaterialsMixin {
    @Inject(method = "lambda$recipes$0(Lnet/neoforged/neoforge/common/conditions/ICondition$IContext;"
            + "Ljava/util/Map;Lnet/minecraft/core/HolderSet$Named;)V",
            at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private static void reforging$checkRawMaterial(ICondition.IContext context, Map<?, ?> definitions,
            HolderSet.Named<?> tag, CallbackInfo ci) {
        Identifier id = tag.key().location();
        if (!id.getNamespace().equals("c") || !id.getPath().startsWith("raw_materials/")) return;
        String material = id.getPath().substring("raw_materials/".length());
        if (!material.startsWith("dyes/") && !material.equals("cinnabar") && !material.equals("uraninite")) return;
        var ingots = TagKey.create(Registries.ITEM, Identifier.fromNamespaceAndPath("c", "ingots/" + material));
        if (context.getTag(ingots).isEmpty()) ci.cancel();
    }
}
