package net.latrox.reforging.pipez.mixin;

import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin(targets = "de.maxhenkel.pipez.capabilities.ModCapabilities", remap = false)
abstract class PipeCapabilityIds {
    @ModifyArg(
            method = "<clinit>",
            at = @At(value = "INVOKE", target = "Lnet/neoforged/neoforge/capabilities/BlockCapability;createSided(Lnet/minecraft/resources/Identifier;Ljava/lang/Class;)Lnet/neoforged/neoforge/capabilities/BlockCapability;"),
            index = 0)
    private static Identifier reforgingPipez$block(Identifier id) {
        return Identifier.fromNamespaceAndPath("reforging_pipez_compat", id.getPath());
    }

    @ModifyArg(
            method = "<clinit>",
            at = @At(value = "INVOKE", target = "Lnet/neoforged/neoforge/capabilities/ItemCapability;createVoid(Lnet/minecraft/resources/Identifier;Ljava/lang/Class;)Lnet/neoforged/neoforge/capabilities/ItemCapability;"),
            index = 0)
    private static Identifier reforgingPipez$item(Identifier id) {
        return Identifier.fromNamespaceAndPath("reforging_pipez_compat", id.getPath());
    }
}
