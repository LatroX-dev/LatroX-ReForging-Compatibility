package net.latrox.reforging.initialization.mixin;

import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LoggerContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** A loader-wide capture level does not mean the user enabled the farm's debug mode. */
@Mixin(targets = "de.markusbordihn.easymobfarm.debug.DebugManager")
public abstract class FarmDebugMode {
    @Shadow private static boolean isDevelopmentEnvironment;

    @Inject(method = "isDebugLevel", at = @At("RETURN"), cancellable = true, require = 1, allow = 1)
    private static void reforging$debugSelection(String name, CallbackInfoReturnable<Boolean> result) {
        if (isDevelopmentEnvironment || !"Easy Mob Farm".equals(name) || !result.getReturnValueZ()) return;
        if (!(LogManager.getContext(false) instanceof LoggerContext context)) return;
        var config = context.getConfiguration();
        if (config.getLoggerConfig(name) == config.getRootLogger()
                && config.getRootLogger().getLevel() == Level.ALL
                && LogManager.getLogger(name).getLevel() == Level.ALL) {
            result.setReturnValue(false);
        }
    }
}
