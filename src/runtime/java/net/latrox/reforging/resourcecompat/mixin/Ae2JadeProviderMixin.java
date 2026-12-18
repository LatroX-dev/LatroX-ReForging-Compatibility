package net.latrox.reforging.resourcecompat.mixin;

import net.latrox.reforging.resourcecompat.Ae2JadeProviders;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import snownee.jade.api.BlockAccessor;
import snownee.jade.api.IServerDataProvider;

/** Change just the adapter argument. AE2 still registers every original block class with Jade. */
@Pseudo
@Mixin(targets = "appeng.integration.modules.jade.JadeModule$1", remap = false)
public abstract class Ae2JadeProviderMixin {
    @Unique private Ae2JadeProviders reforging$providers;

    @ModifyArg(
            method = "addBlockEntityData(Lnet/minecraft/resources/Identifier;Ljava/lang/Class;"
                    + "Lappeng/api/integrations/igtooltip/providers/ServerDataProvider;)V",
            at = @At(value = "INVOKE", target = "Lsnownee/jade/api/IWailaCommonRegistration;"
                    + "registerBlockDataProvider(Lsnownee/jade/api/IServerDataProvider;Ljava/lang/Class;)V"),
            index = 0, remap = false, require = 0, allow = 1)
    private IServerDataProvider<BlockAccessor> reforging$shareAdapter(
            IServerDataProvider<BlockAccessor> adapter, Class<?> host) {
        if (reforging$providers == null) reforging$providers = new Ae2JadeProviders();
        return reforging$providers.bind(adapter, host);
    }
}
