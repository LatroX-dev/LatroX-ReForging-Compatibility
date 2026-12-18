package net.latrox.reforging.graphics.mixin;

import net.latrox.reforging.graphics.ModelShapes;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.p3pp3rf1y.sophisticatedbackpacks.backpack.BackpackShapes;
import net.p3pp3rf1y.sophisticatedbackpacks.client.render.BackpackBlockModel;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "net.p3pp3rf1y.sophisticatedbackpacks.client.render.ClientBackpackShapeProvider", remap = false)
public abstract class BackpackModelShapes {
    @Unique private BackpackShapes.IShapeProvider reforging$models;
    @Unique private int reforging$verified;
    @Unique private boolean reforging$invalid;

    @Inject(method = "rebuildShapes", at = @At("HEAD"), remap = false)
    private void reforging$reset(CallbackInfo callback) {
        reforging$models = null;
        reforging$verified = 0;
        reforging$invalid = false;
    }

    @Inject(method = "getDefaultShapeWithWarning", at = @At("HEAD"), cancellable = true, remap = false)
    private void reforging$extract(BlockState state, Object model, CallbackInfoReturnable<VoxelShape> result) {
        if (reforging$invalid || !(model instanceof BackpackBlockModel.BlockStateModel)) return;
        VoxelShape loaded;
        try {
            if (reforging$models == null) {
                reforging$models = BackpackModelFactory.reforging$load(Minecraft.getInstance().getResourceManager());
            }
            loaded = reforging$models.getShape(state);
        } catch (RuntimeException invalidResource) {
            reforging$invalid = true;
            LoggerFactory.getLogger("ReForgingGeometry").warn(
                    "Unable to extract backpack geometry from the current client resources", invalidResource);
            return;
        }
        if (ModelShapes.matches(loaded, BackpackShapes.getAuthoritativeShapeProvider().getShape(state),
                BackpackShapes.getDefaultShapeProvider().getShape(state))) {
            reforging$verified++;
            result.setReturnValue(loaded);
        }
    }

    @Inject(method = "rebuildShapes", at = @At("RETURN"), remap = false)
    private void reforging$finish(CallbackInfo callback) {
        reforging$models = null;
        if (reforging$verified != 0) {
            LoggerFactory.getLogger("ReForgingGeometry").info(
                    "[REFORGING] Verified {} client backpack model shapes against authoritative geometry",
                    reforging$verified);
        }
    }
}
