package net.latrox.reforging.resourcecompat.mixin;

import com.mojang.blaze3d.systems.RenderSystem;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** SessionSearchTrees can finish a tooltip on a worker after both player references become null. */
@Pseudo
@Mixin(targets = "guideme.internal.hotkey.OpenGuideHotkey", remap = false)
public abstract class GuideMeTooltipMixin {
    @Inject(method = "handleTooltip(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/TooltipFlag;Ljava/util/List;)V",
            at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private static void reforging$guardGuideHotkey(CallbackInfo callback) {
        // Only a visible tooltip may advance the hotkey state or bake glyphs for its progress bar.
        if (!RenderSystem.isOnRenderThread()) callback.cancel();
    }
}
