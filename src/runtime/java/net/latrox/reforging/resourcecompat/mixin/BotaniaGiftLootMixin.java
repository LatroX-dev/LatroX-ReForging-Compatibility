package net.latrox.reforging.resourcecompat.mixin;

import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.neoforged.neoforge.event.LootTableLoadEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Botania treats all entities/ paths as kills. Kiwi digging uses a gift table under that path. */
@Pseudo
@Mixin(targets = "velrondevs.botania.Botania", remap = false)
public abstract class BotaniaGiftLootMixin {
    @Inject(method = "lambda$registerEvents$10(Lnet/neoforged/neoforge/event/LootTableLoadEvent;)V",
            at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private static void reforging$keepKiwiGiftsSeparate(LootTableLoadEvent event, CallbackInfo callback) {
        if (event.getName().getNamespace().equals("jagmkiwis")
                && event.getName().getPath().equals("entities/kiwi_diggables")
                && event.getTable().getParamSet() == LootContextParamSets.GIFT) {
            // Return from this one Botania listener. Never cancel the NeoForge event or replace its table.
            callback.cancel();
        }
    }
}
