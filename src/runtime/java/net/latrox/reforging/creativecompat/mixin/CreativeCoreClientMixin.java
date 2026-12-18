package net.latrox.reforging.creativecompat.mixin;

import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;
import team.creative.creativecore.common.gui.style.GuiStyle;
import team.creative.creativecore.common.gui.style.GuiStyleUtils;

/** CreativeCore runs client setup before the first resource pack reload on NeoForge. */
@Pseudo
@Mixin(targets = "team.creative.creativecore.client.CreativeCoreClient", remap = false)
public abstract class CreativeCoreClientMixin {
    @Redirect(method = "init(Lnet/neoforged/fml/event/lifecycle/FMLClientSetupEvent;)V",
            at = @At(value = "INVOKE", target = "Lteam/creative/creativecore/common/gui/style/GuiStyle;reload()V"),
            require = 0, remap = false)
    private static void reforging$initializeStyle() {
        var resources = Minecraft.getInstance().getResourceManager();
        if (resources.getResource(GuiStyleUtils.DEFAULT_STYLE_LOCATION).isPresent()) {
            GuiStyle.reload();
        } else if (GuiStyle.REGISTRY.getDefault() == null) {
            // Keep the normal bootstrap style until CreativeCore's creativecore:gui
            // reload listener applies the active packs and replaces the registry.
            GuiStyle.REGISTRY.registerDefault("default", new GuiStyle());
        }
    }
}
