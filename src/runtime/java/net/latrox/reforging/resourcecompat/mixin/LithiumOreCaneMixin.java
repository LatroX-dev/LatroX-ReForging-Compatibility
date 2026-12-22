package net.latrox.reforging.resourcecompat.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.latrox.reforging.resourcecompat.OreCaneGrowth;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

/** Lithium bypasses the vanilla dispatch for sparsely ticking sections. */
@Pseudo
@Mixin(targets = "net.caffeinemc.mods.lithium.common.world.section.RandomTickingSectionDataHelper", remap = false)
abstract class LithiumOreCaneMixin {
    @WrapOperation(method = "randomTickNthBlock(Lnet/minecraft/world/level/chunk/LevelChunkSection;I[B"
            + "Lnet/minecraft/server/level/ServerLevel;IIILnet/minecraft/util/RandomSource;)V",
            at = @At(value = "INVOKE", target = OreCaneGrowth.DISPATCH), require = 1, allow = 1, remap = false)
    private static void reforging$naturalOreCaneTick(BlockState state, ServerLevel level, BlockPos pos,
                                                    RandomSource random, Operation<Void> tick) {
        OreCaneGrowth.naturalTick(state, level, pos, random, tick);
    }
}
