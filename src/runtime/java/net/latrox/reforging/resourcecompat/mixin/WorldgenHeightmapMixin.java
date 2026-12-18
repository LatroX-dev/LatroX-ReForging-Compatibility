package net.latrox.reforging.resourcecompat.mixin;

import java.util.Set;
import net.latrox.reforging.resourcecompat.RelativeOrePlacements;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArgs;
import org.spongepowered.asm.mixin.injection.invoke.arg.Args;

/** Split the viewer's own two temporary maps before the fixed-height distribution builder. */
@Pseudo
@Mixin(targets = "de.larsensmods.jeiworldgen.JEIWorldGenMod", remap = false)
public abstract class WorldgenHeightmapMixin {
    @ModifyArgs(method = "buildBiomeData(Lnet/minecraft/core/Registry;Lnet/minecraft/server/MinecraftServer;)V",
            at = @At(value = "INVOKE", target = "Lde/larsensmods/jeiworldgen/util/OreGenDataBuilder;"
                    + "fromRaw(Ljava/util/Map;Ljava/util/Map;Ljava/util/Set;Lnet/minecraft/server/MinecraftServer;)"
                    + "Lde/larsensmods/jeiworldgen/client/OreGenData;"), require = 0, remap = false)
    private static void reforging$splitHeightmaps(Args args) {
        RelativeOrePlacements.collect(args.get(3), !((Set<?>) args.get(2)).isEmpty(), args.get(0), args.get(1));
    }
}
