package net.latrox.reforging.resourcecompat;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

/** Identify one natural selection without changing the state seen by other random-tick hooks. */
public final class OreCaneGrowth {
    public static final String CANE = "com.skniro.growableores.block.init.GrowableOreCaneBlock";
    public static final String TICK = "randomTick(Lnet/minecraft/world/level/block/state/BlockState;"
            + "Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;Lnet/minecraft/util/RandomSource;)V";
    public static final String DISPATCH = "Lnet/minecraft/world/level/block/state/BlockState;randomTick("
            + "Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;Lnet/minecraft/util/RandomSource;)V";

    private record Selection(BlockState state, ServerLevel level, BlockPos pos) {}
    private static final ScopedValue<Selection> NATURAL = ScopedValue.newInstance();

    private OreCaneGrowth() {}

    public static void naturalTick(BlockState state, ServerLevel level, BlockPos pos,
                                   RandomSource random, Operation<Void> tick) {
        if (!CANE.equals(state.getBlock().getClass().getName()) || !state.hasProperty(BlockStateProperties.AGE_15)) {
            tick.call(state, level, pos, random);
            return;
        }
        // Keep the original callback chain, including cancellation and exception handling.
        ScopedValue.where(NATURAL, new Selection(state, level, pos.immutable()))
                .run(() -> tick.call(state, level, pos, random));
    }

    /** Called only after GrowableOres has checked clearance and the configured height limit. */
    public static int inputAge(int age, BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        if (!NATURAL.isBound()) return age;
        Selection selection = NATURAL.get();
        if (selection.state != state || selection.level != level || !selection.pos.equals(pos)) {
            return age;
        }

        // GrowableOres adds one to the returned age, or sprouts and resets at 15.
        if (age <= 10) return age + 2;
        if (age >= 13) return 15;
        // With four or five steps left, round the remaining number of selections stochastically.
        // From age zero this takes five selections 2/3 of the time and six 1/3 of the time (mean 16/3).
        return random.nextInt(3) < age - 10 ? 15 : 14;
    }
}
