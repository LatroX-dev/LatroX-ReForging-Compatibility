package net.latrox.reforging.resourcecompat.mixin;

import net.latrox.reforging.resourcecompat.AtlasAnimations;
import net.minecraft.client.renderer.texture.SpriteLoader;
import net.minecraft.client.renderer.texture.atlas.SpriteResourceLoader;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Restrict frame compaction to atlas loading. Direct PNG and metadata lookups keep their original content. */
@Mixin(SpriteLoader.class)
public abstract class AtlasAnimationsMixin {
    @ModifyVariable(method = "runSpriteSuppliers", argsOnly = true, ordinal = 0, at = @At("HEAD"), require = 0)
    private static SpriteResourceLoader reforging$packFrames(SpriteResourceLoader original) {
        return AtlasAnimations.wrap(original);
    }
}
