package net.latrox.reforging.resourcecompat.mixin;

import at.ridgo8.moreoverlays.util.ReflectionUtil;
import dev.emi.emi.jemi.runtime.JemiIngredientListOverlay;
import dev.emi.emi.screen.EmiScreenManager;
import java.util.stream.Stream;
import net.minecraft.client.gui.components.EditBox;
import net.neoforged.fml.ModList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** JEMI keeps the live search widget on the screen manager, outside its JEI overlay adapter. */
@Pseudo
@Mixin(targets = "at.ridgo8.moreoverlays.itemsearch.JeiModule", remap = false)
public abstract class MoreOverlaysEmiSearchMixin {
    @Redirect(method = "updateModule()V", require = 1, allow = 1, at = @At(value = "INVOKE",
            target = "Lat/ridgo8/moreoverlays/util/ReflectionUtil;findFieldsWithClass(Ljava/lang/Object;Ljava/lang/Class;)Ljava/util/stream/Stream;"))
    private static Stream<?> reforging$findLiveSearch(Object overlay, Class<?> type) {
        if (type == EditBox.class && ModList.get().isLoaded("emi") && overlay instanceof JemiIngredientListOverlay) {
            EditBox box = EmiScreenManager.search;
            if (box != null) return Stream.of(box);
        }
        return ReflectionUtil.findFieldsWithClass(overlay, type);
    }
}
