package net.latrox.reforging.irisprofile.mixin;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import net.irisshaders.iris.shaderpack.loading.ProgramId;
import net.latrox.reforging.irisprofile.PipelineProfiles;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Keep both public Iris assignments intact. Only resolve exact, profiled inputs here. */
@Pseudo
@Mixin(targets = "net.irisshaders.iris.pipeline.programs.ShaderKey", remap = false)
public abstract class IrisPipelineIndex {
    @Inject(method = "findBestMatch", at = @At("HEAD"), cancellable = true, remap = false)
    private static void reforging$profile(RenderPipeline pipeline, ProgramId program, CallbackInfoReturnable<Object> result) {
        Object binding = PipelineProfiles.resolve(pipeline, program);
        if (binding != null) result.setReturnValue(binding);
    }
}
