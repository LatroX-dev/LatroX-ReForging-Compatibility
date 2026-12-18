package net.latrox.reforging.resourcecompat.mixin;

import java.util.function.Supplier;
import java.util.stream.Stream;
import net.latrox.reforging.resourcecompat.SessionTooltipWork;
import net.minecraft.client.multiplayer.SessionSearchTrees;
import net.minecraft.client.searchtree.SearchTree;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = SessionSearchTrees.class, remap = false)
public abstract class SessionTooltipMixin implements SessionTooltipWork.Owner {
    @Unique private SessionTooltipWork reforging$tooltips;

    @Inject(method = "<init>()V", at = @At("RETURN"), require = 1, allow = 1)
    private void reforging$startSearch(CallbackInfo callback) {
        reforging$tooltips = new SessionTooltipWork();
    }

    @Override public void reforging$closeTooltipSearch() {
        reforging$tooltips.close();
    }

    @ModifyArg(method = {
            "updateCreativeTooltips(Lnet/minecraft/core/HolderLookup$Provider;Ljava/util/List;Lnet/minecraft/client/multiplayer/SessionSearchTrees$Key;)V",
            "updateRecipes(Lnet/minecraft/client/ClientRecipeBook;Lnet/minecraft/world/level/Level;)V"
    }, index = 1, require = 2, allow = 2, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/multiplayer/SessionSearchTrees;register(Lnet/minecraft/client/multiplayer/SessionSearchTrees$Key;Ljava/lang/Runnable;)V"))
    private Runnable reforging$sessionReload(Runnable reload) {
        return reforging$tooltips.bind(reload);
    }

    @ModifyArg(method = {"lambda$updateCreativeTooltips$0", "lambda$updateRecipes$0"},
            index = 0, require = 2, allow = 2, at = @At(value = "INVOKE",
            target = "Ljava/util/concurrent/CompletableFuture;supplyAsync(Ljava/util/function/Supplier;Ljava/util/concurrent/Executor;)Ljava/util/concurrent/CompletableFuture;"))
    private static Supplier<SearchTree<?>> reforging$sessionWorker(Supplier<SearchTree<?>> build) {
        return SessionTooltipWork.worker(build);
    }

    @Inject(method = "lambda$getTooltipLines$0", at = @At("HEAD"), require = 1, allow = 1)
    private static void reforging$checkSession(CallbackInfoReturnable<Stream<Component>> callback) {
        SessionTooltipWork.beforeTooltip();
    }
}
