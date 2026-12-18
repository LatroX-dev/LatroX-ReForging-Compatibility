package net.latrox.reforging.worldmetrics.mixin;

import me.lucko.spark.common.metric.Metrics;
import me.lucko.spark.common.platform.WorldMetricsCollector;
import me.lucko.spark.common.platform.world.AsyncWorldInfoProvider;
import me.lucko.spark.common.platform.world.WorldInfoProvider.CountsResult;
import net.latrox.reforging.worldmetrics.Sampler;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Only the periodic world metrics collector. Interactive spark reports still have their original deadlines. */
@Mixin(value = WorldMetricsCollector.class, remap = false)
public abstract class PeriodicCounts {
    @Shadow @Final private AsyncWorldInfoProvider infoProvider;
    @Shadow @Final private Metrics metrics;
    @Unique private Sampler<CountsResult> reforging$counts;

    @Inject(method = "run()V", at = @At("HEAD"), cancellable = true)
    private synchronized void reforging$sample(CallbackInfo ci) {
        if (reforging$counts == null) reforging$counts = new Sampler<>();
        reforging$counts.request(infoProvider::pollCounts, metrics.worldInfo()::record, error ->
                System.getLogger("ReForging/WorldMetrics").log(System.Logger.Level.ERROR, "World sample failed", error));
        ci.cancel();
    }

    @Inject(method = "close()V", at = @At("HEAD"))
    private synchronized void reforging$close(CallbackInfo ci) {
        if (reforging$counts == null) reforging$counts = new Sampler<>();
        System.getLogger("ReForging/WorldMetrics").log(System.Logger.Level.INFO, reforging$counts.close());
    }
}
