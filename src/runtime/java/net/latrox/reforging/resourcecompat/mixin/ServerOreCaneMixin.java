package net.latrox.reforging.resourcecompat.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.latrox.reforging.resourcecompat.OreCaneGrowth;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Vanilla dispatch, also used for dense sections with Lithium. */
@Mixin(ServerLevel.class)
abstract class ServerOreCaneMixin {
    @WrapOperation(method = "tickChunk(Lnet/minecraft/world/level/chunk/LevelChunk;I)V",
            at = @At(value = "INVOKE", target = OreCaneGrowth.DISPATCH), require = 1, allow = 1, remap = false)
    private void reforging$naturalOreCaneTick(BlockState state, ServerLevel level, BlockPos pos,
                                               RandomSource random, Operation<Void> tick) {
        OreCaneGrowth.naturalTick(state, level, pos, random, tick);
    }
}
