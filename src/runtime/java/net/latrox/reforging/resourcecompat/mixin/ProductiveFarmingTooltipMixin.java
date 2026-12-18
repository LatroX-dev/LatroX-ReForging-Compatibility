package net.latrox.reforging.resourcecompat.mixin;

import cy.jdkdigital.productivefarming.Config;
import net.neoforged.neoforge.common.ModConfigSpec;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** A client search-tree worker may finish indexing items after the world has closed. */
@Pseudo
@Mixin(targets = "cy.jdkdigital.productivefarming.event.EventHandler", remap = false)
public abstract class ProductiveFarmingTooltipMixin {
    @Redirect(method = "itemTooltip(Lnet/neoforged/neoforge/event/entity/player/ItemTooltipEvent;)V",
            require = 1, allow = 1, at = @At(value = "INVOKE",
            target = "Lnet/neoforged/neoforge/common/ModConfigSpec$BooleanValue;get()Ljava/lang/Object;"))
    private static Object reforging$externalCropStats(ModConfigSpec.BooleanValue setting) {
        if (!Config.SERVER_CONFIG.isLoaded()) return Boolean.FALSE;
        try {
            // A concurrent cache reset may also clear the old value during get().
            return Boolean.TRUE.equals(setting.get());
        } catch (IllegalStateException ex) {
            // SERVER_CONFIG can be detached between the two calls on another thread.
            if (Config.SERVER_CONFIG.isLoaded()
                    || !"Cannot get config value before config is loaded.".equals(ex.getMessage())) throw ex;
            return Boolean.FALSE;
        }
    }
}
