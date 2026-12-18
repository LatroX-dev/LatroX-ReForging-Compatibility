package net.latrox.reforging.questlock.mixin;

import net.latrox.reforging.questlock.QuestAuthoring;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets = "dev.tysontheember.embersquesting.client.editor.ClientEditor", remap = false)
abstract class ClientEditorMixin {
    // The local integrated server remains present when its owner opens the world to LAN.
    @Inject(method = "allowed()Z", at = @At("HEAD"), cancellable = true, require = 1)
    private static void reforging$guardEditorControls(CallbackInfoReturnable<Boolean> result) {
        if (!QuestAuthoring.enabled() || !Minecraft.getInstance().hasSingleplayerServer()) {
            result.setReturnValue(false);
        }
    }
}
