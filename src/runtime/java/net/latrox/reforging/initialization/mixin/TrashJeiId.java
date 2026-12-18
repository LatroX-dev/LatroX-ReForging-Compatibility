package net.latrox.reforging.initialization.mixin;

import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Querying a plugin ID must not initialize a network channel in JEI's mod context. */
@Mixin(targets = "com.supermartijn642.trashcans.compat.jei.TrashCansJEIPlugin")
public abstract class TrashJeiId {
    @Redirect(method = "getPluginUid", require = 1, allow = 1, at = @At(value = "INVOKE",
            target = "Lcom/supermartijn642/trashcans/TrashCans;identifier(Ljava/lang/String;)Lnet/minecraft/resources/Identifier;"))
    private Identifier reforging$identifier(String path) {
        return Identifier.fromNamespaceAndPath("trashcans", path);
    }
}
