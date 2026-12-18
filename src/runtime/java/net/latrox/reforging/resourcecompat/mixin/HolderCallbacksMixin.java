package net.latrox.reforging.resourcecompat.mixin;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import net.minecraft.core.HolderSet;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Parallel decoding of composite biome selectors registers listeners on shared named sets.
 * Keep registration and bind's iteration safe without holding a lock while callbacks run.
 */
@Mixin(HolderSet.Named.class)
public abstract class HolderCallbacksMixin {
    @Shadow(remap = false)
    private List<Runnable> invalidationCallbacks;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void reforging$snapshotCallbacks(CallbackInfo callback) {
        if (invalidationCallbacks.getClass() == ArrayList.class) {
            invalidationCallbacks = new CopyOnWriteArrayList<>(invalidationCallbacks);
        }
    }
}
