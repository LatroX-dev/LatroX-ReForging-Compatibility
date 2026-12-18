package net.latrox.reforging.resourcecompat.mixin;

import dev.emi.emi.api.EmiApi;
import dev.emi.emi.api.stack.EmiStack;
import dev.emi.emi.config.EmiConfig;
import dev.emi.emi.jemi.runtime.JemiIngredientListOverlay;
import mezz.jei.api.runtime.IJeiRuntime;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.ModList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** EMI binds are mutable and configured separately from vanilla KeyMapping registrations. */
@Pseudo
@Mixin(targets = "vazkii.patchouli.client.jei.PatchouliJeiPlugin", remap = false)
public abstract class PatchouliEmiBindingsMixin {
    @Shadow(remap = false) private static IJeiRuntime jeiRuntime;

    // The plugin ID is initialized first. JEMI resolves its real bindings on each book key event.
    @Inject(method = "<clinit>()V", require = 1, allow = 1, cancellable = true, at = @At(value = "INVOKE",
            target = "Lvazkii/patchouli/mixin/client/AccessorKeyMapping;getAllKeyMappings()Ljava/util/Map;"))
    private static void reforging$deferEmiBindings(CallbackInfo ci) {
        if (ModList.get().isLoaded("emi")) ci.cancel();
    }

    @Inject(method = "handleRecipeKeybind(Lnet/minecraft/client/input/KeyEvent;Lnet/minecraft/world/item/ItemStack;)Z",
            require = 1, allow = 1, at = @At("HEAD"), cancellable = true)
    private static void reforging$lookupInEmi(KeyEvent key, ItemStack stack, CallbackInfoReturnable<Boolean> cir) {
        if (!ModList.get().isLoaded("emi") || jeiRuntime == null || stack.isEmpty()
                || !(jeiRuntime.getIngredientListOverlay() instanceof JemiIngredientListOverlay)) return;
        if (EmiConfig.viewRecipes.matchesKey(key.key(), key.scancode())) {
            EmiApi.displayRecipes(EmiStack.of(stack));
            cir.setReturnValue(true);
        } else if (EmiConfig.viewUses.matchesKey(key.key(), key.scancode())) {
            EmiApi.displayUses(EmiStack.of(stack));
            cir.setReturnValue(true);
        }
    }
}
