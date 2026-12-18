package net.latrox.reforging.resourcecompat.alitrade.mixin;

import com.yanny.ali.manager.AliServerRegistry;
import java.util.Map;
import net.latrox.reforging.resourcecompat.alitrade.ProfessionPages;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Limit the page-building traversal only. Trader detection and the public registry stay complete. */
@Pseudo
@Mixin(targets = "com.yanny.ali.network.AbstractServer", remap = false)
public abstract class ActiveProfessions {
    @Redirect(method = "processTrades", at = @At(value = "INVOKE",
            target = "Lcom/yanny/ali/manager/AliServerRegistry;getTrades()Ljava/util/Map;"), require = 1)
    private static Map<Identifier, AliServerRegistry.Trades> reforging$activeProviders(AliServerRegistry registry) {
        return ProfessionPages.forDisplay(registry);
    }
}
