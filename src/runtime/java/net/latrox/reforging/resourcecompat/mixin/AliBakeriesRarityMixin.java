package net.latrox.reforging.resourcecompat.mixin;

import com.yanny.ali.plugin.EnumTypes;
import java.util.Map;
import net.minecraft.world.item.Rarity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Include Bakeries' enum extensions in ALI's English catalogue as well as the client language pack. */
@Pseudo
@Mixin(targets = "com.yanny.ali.datagen.LanguageHolder", remap = false)
public abstract class AliBakeriesRarityMixin {
    @Shadow(remap = false) @Final public static Map<String, String> TRANSLATION_MAP;

    @Inject(method = "verifyEnumTranslations()V", at = @At("HEAD"), require = 0, remap = false)
    private static void reforging$registerBakeriesRarities(CallbackInfo ci) {
        for (Rarity rarity : Rarity.values()) {
            String name = switch (rarity.name()) {
                case "BAKERIES_ADVANCED" -> "Advanced";
                case "BAKERIES_TARO" -> "Taro";
                default -> null;
            };
            if (name != null) {
                TRANSLATION_MAP.putIfAbsent(EnumTypes.key(rarity), name);
            }
        }
    }
}
