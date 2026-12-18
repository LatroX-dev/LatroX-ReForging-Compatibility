package net.latrox.reforging.graphics.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.latrox.reforging.graphics.GeometryCapture;
import net.minecraft.client.model.geom.ModelPart;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Pseudo
@Mixin(targets = "com.arcadia.pets.client.model.PurchasedGeometry", remap = false)
public abstract class PetModelBake {
    @Redirect(method = "convert", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/model/geom/ModelPart$Cube;compile(Lcom/mojang/blaze3d/vertex/PoseStack$Pose;Lcom/mojang/blaze3d/vertex/VertexConsumer;III)V"),
            remap = false)
    private static void reforging$capture(ModelPart.Cube cube, PoseStack.Pose pose, VertexConsumer destination,
                                         int light, int overlay, int color) {
        GeometryCapture.collect(cube, pose, destination, light, overlay, color);
    }
}
