package net.latrox.reforging.resourcecompat.mixin;

import net.latrox.reforging.resourcecompat.SessionTooltipWork;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.SessionSearchTrees;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = ClientPacketListener.class, remap = false)
public abstract class CloseTooltipSearchMixin {
    @Shadow @Final private SessionSearchTrees searchTrees;

    @Inject(method = "close()V", at = @At("HEAD"), require = 1, allow = 1)
    private void reforging$endSearch(CallbackInfo callback) {
        ((SessionTooltipWork.Owner) searchTrees).reforging$closeTooltipSearch();
    }
}
