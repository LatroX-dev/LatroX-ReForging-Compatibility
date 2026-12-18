package net.latrox.reforging.resourcecompat;

import com.notker.xp_storage.regestry.ModFluids;
import java.util.Map;
import net.minecraft.client.renderer.block.FluidModel;
import net.minecraft.client.resources.model.sprite.Material;
import net.minecraft.client.resources.model.sprite.MaterialBaker;
import net.minecraft.world.level.material.Fluid;
import net.neoforged.neoforge.client.event.RegisterFluidModelsEvent;
import net.neoforged.neoforge.client.fluid.FluidTintSource;

/** Client-only bridge from XP Obelisk's existing Architectury attributes to NeoForge material baking. */
public final class ExperienceFluidModels {
    private ExperienceFluidModels() {}

    public static void addMissing(Map<Fluid, FluidModel> models, MaterialBaker materials) {
        var attributes = ModFluids.XP_FLUID_ATTRIBUTES;
        Fluid source = attributes.getSourceFluid();
        Fluid flowing = attributes.getFlowingFluid();
        if (models.containsKey(source) && models.containsKey(flowing)) return;
        var overlay = attributes.getOverlayTexture();
        FluidTintSource tint = state -> attributes.getColor();
        var model = new FluidModel.Unbaked(new Material(attributes.getSourceTexture()),
                new Material(attributes.getFlowingTexture()), overlay == null ? null : new Material(overlay), tint);
        var registration = new RegisterFluidModelsEvent(models, materials);
        if (!models.containsKey(source)) registration.register(model, source);
        if (!models.containsKey(flowing)) registration.register(model, flowing);
    }
}
