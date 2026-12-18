package net.latrox.reforging.beetooltips.mixin;

import cy.jdkdigital.productivebees.ProductiveBeesConfig;
import net.neoforged.neoforge.common.ModConfigSpec;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(targets = "cy.jdkdigital.productivebees.event.EventHandler")
public class UpgradeTooltip {
    /** Creative search can still build upgrade tooltips after the server has
     * unloaded its config. Leave formatting and all live values to the mod. */
    @Redirect(method = "addUpgradeTooltip(Lcy/jdkdigital/productivelib/event/UpgradeTooltipEvent;)V",
            at = @At(value = "INVOKE", target = "Lnet/neoforged/neoforge/common/ModConfigSpec$DoubleValue;get()Ljava/lang/Object;"),
            require = 9, allow = 9)
    private static Object reforging$upgradeValue(ModConfigSpec.DoubleValue value) {
        if (!ProductiveBeesConfig.SERVER_CONFIG.isLoaded()) return value.getDefault();
        try {
            Double configured = value.get();
            // The unload callback may also clear the cached value between
            // ConfigValue.get() checking its field and returning that field.
            return configured != null ? configured : value.getDefault();
        } catch (IllegalStateException failure) {
            if (!"Cannot get config value before config is loaded.".equals(failure.getMessage())
                    || ProductiveBeesConfig.SERVER_CONFIG.isLoaded()) throw failure;
            return value.getDefault();
        }
    }
}
