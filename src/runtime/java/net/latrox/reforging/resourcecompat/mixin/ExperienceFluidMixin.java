package net.latrox.reforging.resourcecompat.mixin;

import java.util.Map;
import net.latrox.reforging.resourcecompat.ExperienceFluidModels;
import net.minecraft.client.renderer.block.FluidModel;
import net.minecraft.client.resources.model.sprite.MaterialBaker;
import net.minecraft.world.level.material.Fluid;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.client.ClientHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Give all native event listeners first choice, including any updated XP Obelisk client. */
@Mixin(value = ClientHooks.class, remap = false)
public abstract class ExperienceFluidMixin {
    @Inject(method = "gatherFluidModels", remap = false, require = 0,
            at = @At(value = "INVOKE", shift = At.Shift.AFTER,
                    target = "Lnet/neoforged/fml/ModLoader;postEvent(Lnet/neoforged/bus/api/Event;)V"))
    private static void reforging$fillExperienceModels(Map<Fluid, FluidModel> models, MaterialBaker materials,
            CallbackInfoReturnable<Map<Fluid, FluidModel>> callback) {
        if (ModList.get().isLoaded("xps") && ModList.get().isLoaded("architectury")) {
            ExperienceFluidModels.addMissing(models, materials);
        }
    }
}
