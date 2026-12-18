package net.latrox.reforging.emilifecycle.mixin;

import dev.emi.emi.runtime.EmiReloadManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value = EmiReloadManager.class, remap = false)
public interface ReloadManagerAccess {
    @Accessor("thread") static void reforging$setThread(Thread thread) { throw new AssertionError(); }
    @Accessor("status") static void reforging$setStatus(int status) { throw new AssertionError(); }
    @Accessor("status") static int reforging$getStatus() { throw new AssertionError(); }
    @Accessor("clear") static void reforging$setClear(boolean clear) { throw new AssertionError(); }
    @Accessor("restart") static void reforging$setRestart(boolean restart) { throw new AssertionError(); }
    @Accessor("loadedResourcesMask") static void reforging$setLoadedResourcesMask(int mask) { throw new AssertionError(); }
}
