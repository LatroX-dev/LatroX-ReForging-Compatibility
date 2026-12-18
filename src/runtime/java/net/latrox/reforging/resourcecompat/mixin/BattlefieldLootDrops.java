package net.latrox.reforging.resourcecompat.mixin;

import com.klikli_dev.occultism.integration.jei.impl.recipes.BattlefieldRecipeJEI;
import java.util.List;
import net.latrox.reforging.resourcecompat.BattlefieldDisplayDrops;
import net.latrox.reforging.resourcecompat.ReSourceCanonicalBridge;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Retains declared Amethyst Fish Fluxite on zero-rolls and aligns Dimensional Battlefield
 * JEI/EMI outputs with live ReSource canonical loot when ReSource Unified is active.
 */
@Mixin(value = BattlefieldRecipeJEI.class, remap = false)
abstract class BattlefieldLootDrops {
    @Shadow
    private static void addDrop(List<ItemStack> drops, ItemStack stack) {
        throw new AssertionError();
    }

    @Inject(method = "getMobDrops", at = @At("RETURN"))
    private static void reforging$supplementAmethystFishFluxite(
            EntityType<?> entityType,
            LivingEntity entity,
            ServerLevel level,
            CallbackInfoReturnable<List<ItemStack>> cir) {
        List<ItemStack> drops = cir.getReturnValue();
        BattlefieldDisplayDrops.supplementAmethystFishFluxite(
                entityType, entity, level, drops, stack -> addDrop(drops, stack));
    }

    @Redirect(method = "addDrop", at = @At(value = "INVOKE", target = "Ljava/util/List;add(Ljava/lang/Object;)Z"))
    private static boolean reforging$addCanonicalDrop(List<ItemStack> drops, Object element) {
        ItemStack stack = (ItemStack) element;
        if (!ReSourceCanonicalBridge.isActive()) {
            return drops.add(stack);
        }
        ItemStack converted = ReSourceCanonicalBridge.canonicalDrop(stack);
        if (converted.isEmpty()) return false;
        for (ItemStack existing : drops) {
            if (ItemStack.isSameItemSameComponents(existing, converted)) return false;
        }
        return drops.add(converted);
    }
}
