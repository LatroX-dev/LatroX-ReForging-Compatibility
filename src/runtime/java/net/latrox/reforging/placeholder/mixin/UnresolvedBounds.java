package net.latrox.reforging.placeholder.mixin;

import net.minecraft.world.level.levelgen.DensityFunction;
import org.spongepowered.asm.mixin.Mixin;

/** A wrapper is unresolved until Lithostitched substitutes the target function.
 * Report the same conservative interval as an unbound vanilla holder. */
@Mixin(targets = "dev.worldgen.lithostitched.impl.worldgen.densityfunction.marker.WrappedMarkerDensityFunction", remap = false)
public abstract class UnresolvedBounds implements DensityFunction {
    @Override public double minValue() { return Double.NEGATIVE_INFINITY; }
    @Override public double maxValue() { return Double.POSITIVE_INFINITY; }
}
