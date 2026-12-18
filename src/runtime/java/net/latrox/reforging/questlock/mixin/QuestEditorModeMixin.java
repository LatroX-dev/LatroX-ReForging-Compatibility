package net.latrox.reforging.questlock.mixin;

import net.latrox.reforging.questlock.QuestAuthoring;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(targets = "dev.tysontheember.embersquesting.edit.QuestEditor", remap = false)
abstract class QuestEditorModeMixin {
    @Shadow
    public static boolean mayEdit(ServerPlayer player) {
        throw new AssertionError();
    }

    // Reuse Ember's refusal and reply when a client sends a forged enable request.
    @Redirect(method = "mode(Lnet/minecraft/server/level/ServerPlayer;Z)V", at = @At(value = "INVOKE",
            target = "Ldev/tysontheember/embersquesting/edit/QuestEditor;mayEdit(Lnet/minecraft/server/level/ServerPlayer;)Z"),
            require = 1, allow = 1)
    private static boolean reforging$allowMode(ServerPlayer player) {
        return QuestAuthoring.allowsHost(player) && mayEdit(player);
    }
}
