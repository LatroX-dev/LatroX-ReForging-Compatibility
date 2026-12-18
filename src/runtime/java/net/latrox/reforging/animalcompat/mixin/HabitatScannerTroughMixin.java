package net.latrox.reforging.animalcompat.mixin;

import com.leclowndu93150.animalweights.habitat.HabitatScanner;
import net.latrox.reforging.animalcompat.AnimalTroughCompat;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = HabitatScanner.class, remap = false)
public abstract class HabitatScannerTroughMixin {
    @Inject(method = "isFeedingTroughWithFood", at = @At("HEAD"), cancellable = true)
    private static void reforging$isFeedingTroughWithFood(
        Animal animal, BlockEntity blockEntity, CallbackInfoReturnable<Boolean> cir
    ) {
        cir.setReturnValue(AnimalTroughCompat.isTroughWithFood(animal, blockEntity));
    }

    @Inject(method = "eatFromFeedingTrough", at = @At("HEAD"), cancellable = true)
    private static void reforging$eatFromFeedingTrough(
        Animal animal, Level level, BlockPos pos, CallbackInfo ci
    ) {
        AnimalTroughCompat.consumeFood(animal, level, pos);
        ci.cancel();
    }
}
