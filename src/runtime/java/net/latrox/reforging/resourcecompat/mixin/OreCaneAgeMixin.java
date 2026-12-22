package net.latrox.reforging.resourcecompat.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.latrox.reforging.resourcecompat.OreCaneGrowth;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

@Pseudo
@Mixin(targets = OreCaneGrowth.CANE, remap = false)
abstract class OreCaneAgeMixin {
    @ModifyExpressionValue(method = OreCaneGrowth.TICK,
            at = @At(value = "INVOKE", target = "Ljava/lang/Integer;intValue()I"),
            require = 1, allow = 1, remap = false)
    private int reforging$naturalOreCaneAge(int age, BlockState state, ServerLevel level,
                                            BlockPos pos, RandomSource random) {
        return OreCaneGrowth.inputAge(age, state, level, pos, random);
    }
}
