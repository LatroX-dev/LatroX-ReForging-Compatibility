package net.latrox.reforging.pipez.mixin;

import de.maxhenkel.pipez.Filter;
import de.maxhenkel.pipez.GasFilter;
import de.maxhenkel.pipez.corelib.FontColorUtils;
import mekanism.api.MekanismAPI;
import mekanism.api.chemical.ChemicalStack;
import mekanism.common.capabilities.Capabilities;
import net.latrox.reforging.pipez.ChemicalTargets;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.transfer.access.ItemAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "de.maxhenkel.pipez.gui.FilterScreen", remap = false)
abstract class ChemicalFilterScreen {
    @Shadow private Filter<?, ?> filter;
    @Shadow private EditBox item;
    @Shadow private Button submitButton;
    @Shadow public abstract void onInsertStack(ChemicalStack stack);

    @Inject(method = "onItemTextChanged", at = @At("HEAD"), cancellable = true)
    private void reforgingPipez$text(String text, CallbackInfo info) {
        if (!(filter instanceof GasFilter gas)) return;
        String cleaned = text.trim();
        boolean single = !cleaned.startsWith("#");
        var id = Identifier.tryParse(single ? cleaned : cleaned.substring(1));
        var registry = MekanismAPI.CHEMICAL_REGISTRY;
        boolean known = id != null && !cleaned.isEmpty() && (single ? registry.containsKey(id)
                : registry.get(TagKey.create(registry.key(), id)).isPresent());
        gas.setTag(id != null && !cleaned.isEmpty() && !cleaned.equals("#") ? ChemicalTargets.named(single, id) : null);
        item.setTextColor(known || cleaned.isEmpty() ? FontColorUtils.WHITE : FontColorUtils.getFontColor(ChatFormatting.DARK_RED));
        info.cancel();
    }

    @Inject(method = "containerTick", at = @At("RETURN"))
    private void reforgingPipez$validate(CallbackInfo info) {
        if (filter instanceof GasFilter && !item.getValue().isBlank() && filter.getTag() == null) {
            submitButton.active = false;
        }
    }

    @Inject(method = "onInsertStack(Lmekanism/api/chemical/ChemicalStack;)V", at = @At("HEAD"), cancellable = true)
    private void reforgingPipez$select(ChemicalStack stack, CallbackInfo info) {
        if (!(filter instanceof GasFilter)) return;
        if (stack != null && !stack.isEmpty()) {
            item.setValue(MekanismAPI.CHEMICAL_REGISTRY.getKey(stack.getChemical()).toString());
        }
        info.cancel();
    }

    @Inject(method = "onInsertStack(Lnet/minecraft/world/item/ItemStack;)V", at = @At("HEAD"), cancellable = true)
    private void reforgingPipez$selectTank(ItemStack tank, CallbackInfo info) {
        if (!(filter instanceof GasFilter) || tank.isEmpty()) return;
        var storage = ItemAccess.forStack(tank).getCapability(Capabilities.CHEMICAL.item());
        if (storage != null) {
            for (int slot = 0; slot < storage.size(); slot++) {
                if (!storage.getResource(slot).isEmpty() && storage.getAmountAsLong(slot) > 0) {
                    onInsertStack(storage.getResource(slot).toStack(1));
                    break;
                }
            }
        }
        info.cancel();
    }
}
