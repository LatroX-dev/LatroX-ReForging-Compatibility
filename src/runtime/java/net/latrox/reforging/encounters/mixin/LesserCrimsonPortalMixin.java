package net.latrox.reforging.encounters.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

/** Retain ReForging's local portal encounters after Thaumaturge's 1.1 refactor. */
@Pseudo
@Mixin(targets = "com.leclowndu93150.thaumaturge.content.entity.EntityCultistPortalLesser", remap = false)
public abstract class LesserCrimsonPortalMixin {
    @ModifyConstant(method = "awakenIfWatched(Lnet/minecraft/server/level/ServerLevel;)V",
            constant = @Constant(doubleValue = 32.0), require = 1, expect = 1, allow = 1, remap = false)
    private double reforging$crimsonActivationRange(double original) {
        return 12.0;
    }

    // The other 32.0 in this method counts nearby cultists. Leave it untouched
    // so moving minions cannot evade the existing local simultaneous limit.
    @ModifyConstant(method = "runSpawnCycle(Lnet/minecraft/server/level/ServerLevel;)V",
            constant = @Constant(doubleValue = 32.0, ordinal = 0),
            require = 1, expect = 1, allow = 1, remap = false)
    private double reforging$crimsonSpawnRange(double original) {
        return 12.0;
    }

    @ModifyConstant(method = "cultistCap(Lnet/minecraft/server/level/ServerLevel;)I", constant = {
            @Constant(intValue = 6), @Constant(intValue = 4), @Constant(intValue = 2)
    }, require = 3, expect = 3, allow = 3, remap = false)
    private static int reforging$crimsonLocalLimit(int original) {
        return original / 2;
    }

    // The old post-decrement produced 201..400 ticks between attempts after
    // our 200+random(200) patch. The new pre-decrement needs 201+random(200).
    @ModifyConstant(method = "runSpawnCycle(Lnet/minecraft/server/level/ServerLevel;)V",
            constant = @Constant(intValue = 51), require = 1, expect = 1, allow = 1, remap = false)
    private int reforging$crimsonDelayBase(int original) {
        return 201;
    }

    @ModifyConstant(method = "runSpawnCycle(Lnet/minecraft/server/level/ServerLevel;)V",
            constant = @Constant(intValue = 50), require = 1, expect = 1, allow = 1, remap = false)
    private int reforging$crimsonDelaySpread(int original) {
        return 200;
    }
}
