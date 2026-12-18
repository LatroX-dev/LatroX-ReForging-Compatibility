package net.latrox.reforging.questlock.mixin;

import net.latrox.reforging.questlock.QuestAuthoring;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets = "dev.tysontheember.embersquesting.edit.Editors", remap = false)
abstract class EditorSessionMixin {
    // Mutations, template saves and other in-editor actions all check this server-side predicate.
    @Inject(method = "isEditor(Lnet/minecraft/server/level/ServerPlayer;)Z", at = @At("RETURN"),
            cancellable = true, require = 1)
    private static void reforging$guardSession(ServerPlayer player, CallbackInfoReturnable<Boolean> result) {
        if (result.getReturnValueZ() && !QuestAuthoring.allowsHost(player)) {
            result.setReturnValue(false);
        }
    }
}
