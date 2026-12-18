package net.latrox.reforging.initialization.mixin;

import java.util.Arrays;
import java.util.Map;
import net.minecraft.world.item.DyeColor;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Handle the neutral dye before scanning the palette for unexpected colorless entries. */
@Mixin(targets = "net.mehvahdjukaar.supplementaries.common.items.components.ConfettiColors")
public abstract class ConfettiPalette {
    @Shadow @Final protected static Map<DyeColor, Integer> COLOR_TO_DIFFUSE;
    @Shadow @Final protected static Map<Integer, DyeColor> DIFFUSE_TO_COLOR;
    @Shadow private static int dyeToRGB(DyeColor color) { throw new AssertionError(); }

    @Redirect(method = "<clinit>", require = 1, allow = 1, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/item/DyeColor;values()[Lnet/minecraft/world/item/DyeColor;"))
    private static DyeColor[] reforging$palette() {
        var colors = DyeColor.values();
        if (colors.length == 0 || colors[0] != DyeColor.WHITE) return colors;
        var white = DyeColor.WHITE;
        int argb = white.getTextColor();
        if (argb != 0xffffffff || dyeToRGB(white) != argb) return colors;
        COLOR_TO_DIFFUSE.put(white, argb);
        DIFFUSE_TO_COLOR.putIfAbsent(argb, white);
        return Arrays.copyOfRange(colors, 1, colors.length);
    }
}
