package net.latrox.reforging.reload.client.mixin;

import it.unimi.dsi.fastutil.objects.Object2IntMap;
import java.util.OptionalInt;
import net.latrox.reforging.reload.client.ModelGenerationColorCache;
import net.latrox.reforging.reload.client.LiveSpriteLookup;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.BlockStateModelSet;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Atlas apply disposes old SpriteContents before ModelManager installs new models.
 * Never sample the model-held sprite: resolve its identifier in the live atlas.
 * The same fix serves normal ant/octopus rendering and Xaero's icon renderer.
 */
@Pseudo
@Mixin(targets = {
        "com.github.alexthe666.alexsmobs.client.render.OctopusColorRegistry",
        "com.github.alexthe668.alexsmobs.client.render.OctopusColorRegistry"
}, remap = false)
public abstract class AlexOctopusColorReloadMixin {
    @Shadow public static Object2IntMap<String> TEXTURES_TO_COLOR;
    @Unique private static final ModelGenerationColorCache reforging$colors = new ModelGenerationColorCache();

    @Inject(method = "getBlockColor(Lnet/minecraft/world/level/block/state/BlockState;)I",
            at = @At("HEAD"), cancellable = true, require = 1, remap = false)
    private static void reforging$sampleLiveSprite(BlockState state, CallbackInfoReturnable<Integer> cir) {
        Minecraft minecraft = Minecraft.getInstance();
        BlockStateModelSet models = minecraft.getModelManager().getBlockStateModelSet();
        int color = reforging$colors.get(models, state.toString(), TEXTURES_TO_COLOR, () -> {
            TextureAtlasSprite modelSprite = models.get(state).particleMaterial().sprite();
            // Atlas upload is synchronous on this render thread: its new map is already
            // installed when rendering resumes. Only the models can still be old here.
            // A removed sprite gets a transient neutral tint, never a cached missing color.
            TextureAtlasSprite liveSprite = LiveSpriteLookup.resolve(minecraft.getAtlasManager(),
                    modelSprite.atlasLocation(), modelSprite.contents().name());
            if (!liveSprite.contents().name().equals(modelSprite.contents().name())) return OptionalInt.empty();
            return OptionalInt.of(ModelGenerationColorCache.averageArgb(
                    liveSprite.contents().width(), liveSprite.contents().height(),
                    (x, y) -> liveSprite.getPixelRGBA(0, x, y)));
        });
        cir.setReturnValue(color);
    }
}
