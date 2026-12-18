// SPDX-License-Identifier: MIT
// Adapted selected methods: Sushi Go Crafting by Buuz135, Copyright (c) 2018.
// ReForging integration Copyright (c) 2026 LatroX. See THIRD_PARTY_NOTICES.txt.
package net.latrox.reforging.sushi.mixin;

import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import net.latrox.reforging.sushi.FoodCompat;
import com.buuz135.sushigocrafting.api.IFoodIngredient;
import com.buuz135.sushigocrafting.api.IFoodType;
import com.buuz135.sushigocrafting.api.impl.FoodAPI;
import com.buuz135.sushigocrafting.api.impl.FoodHelper;
import com.buuz135.sushigocrafting.cap.SushiWeightDiscoveryCapability;
import com.buuz135.sushigocrafting.client.gui.RollerWeightSelectorButtonComponent;
import com.buuz135.sushigocrafting.client.gui.provider.RollerAssetProvider;
import com.buuz135.sushigocrafting.component.FoodTypeButtonComponent;
import com.buuz135.sushigocrafting.component.RollerCraftButtonComponent;
import com.buuz135.sushigocrafting.item.FoodItem;
import com.buuz135.sushigocrafting.item.SushiDataComponent;
import com.buuz135.sushigocrafting.proxy.SushiContent;
import com.hrznstudio.titanium.annotation.Save;
import com.hrznstudio.titanium.block.tile.ActiveTile;
import com.hrznstudio.titanium.client.screen.asset.IAssetProvider;
import com.hrznstudio.titanium.component.inventory.InventoryComponent;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Containers;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.items.ItemHandlerHelper;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import com.buuz135.sushigocrafting.tile.machinery.RollerTile;

@Mixin(value = RollerTile.class, remap = false)
public abstract class RollerMixin {

    @Shadow @Final private InventoryComponent<RollerTile> slots;
    @Shadow @Final private RollerTile.WeightTracker weightTracker;
    @Shadow @Final private InventoryComponent<RollerTile> spices;
    @Shadow private String selected;
    @Shadow private int craftProgress;
    @Inject(method = "onClick", at = @At("HEAD"), cancellable = true, require = 1)
    private void reforging$rollHook(Player player, CallbackInfo ci) { reforging$roll(player); ci.cancel(); }
    @Unique
    private void reforging$roll(Player player) {
        if (((RollerTile)(Object)this).isServer()) {
            FoodAPI.get().getTypeFromName(selected).ifPresent(iFoodType -> {
                boolean allFull = true;
                for (int i1 = 0; i1 < slots.getSlots(); i1++) {
                    if (i1 < iFoodType.getFoodIngredients().size()) {
                        IFoodIngredient ingredient = FoodAPI.get().getIngredientFromItem(slots.getStackInSlot(i1).getItem());
                        if (!ingredient.isEmpty() && !ingredient.getIngredientConsumer().canConsume(ingredient, slots.getStackInSlot(i1), weightTracker.getWeights().get(i1))) {
                            allFull = false;
                            break;
                        }
                    }
                }
                if (allFull) {
                    ++craftProgress;
                    if (craftProgress >= 4) {
                        Random random = new Random(((ServerLevel) ((RollerTile)(Object)this).getLevel()).getSeed() + selected.hashCode());
                        craftProgress = 0;
                        List<IFoodIngredient> foodIngredients = new ArrayList<>();
                        List<Integer> weightValues = new ArrayList<>();
                        AtomicReference<ItemStack> discovery = new AtomicReference<>(ItemStack.EMPTY);
                        for (int slot = 0; slot < slots.getSlots(); slot++) {
                            if (slot < iFoodType.getFoodIngredients().size()) {
                                IFoodIngredient ingredient = FoodAPI.get().getIngredientFromItem(slots.getStackInSlot(slot).getItem());
                                foodIngredients.add(ingredient);
                            }
                        }
                        FoodItem item = FoodHelper.getFoodFromIngredients(selected, foodIngredients);
                        if (item != null) {
                            ItemStack stack = new ItemStack(item);
                            List<ItemStack> qualityIngredients = new ArrayList<>();
                            for (int q = 0; q < slots.getSlots(); q++) {
                                if (q < iFoodType.getFoodIngredients().size() && !slots.getStackInSlot(q).isEmpty()) qualityIngredients.add(slots.getStackInSlot(q).copyWithCount(1));
                            }
                            for (int q = 0; q < spices.getSlots(); q++) {
                                ItemStack spice = spices.getStackInSlot(q);
                                IFoodIngredient foodSpice = FoodAPI.get().getIngredientFromItem(spice.getItem());
                                if (!spice.isEmpty() && !foodSpice.isEmpty() && foodSpice.getIngredientConsumer().canConsume(foodSpice, spice, 0)) qualityIngredients.add(spice.copyWithCount(1));
                            }
                            for (int slot = 0; slot < slots.getSlots(); slot++) {
                                if (slot < iFoodType.getFoodIngredients().size()) {
                                    IFoodIngredient ingredient = foodIngredients.get(slot);
                                    ItemStack remaining = slots.getStackInSlot(slot);
                                    ingredient.getIngredientConsumer().consume(ingredient, remaining, weightTracker.getWeights().get(slot));
                                    slots.setStackInSlot(slot, remaining);
                                    int value = random.nextInt(5) - weightTracker.getWeights().get(slot);
                                    weightValues.add(value);
                                    if (value == 0 && !ingredient.isEmpty()) {
                                        int finalSlot = slot;
                                        var iSushiWeightDiscovery = player.getData(SushiContent.AttachmentTypes.SUSHI_WEIGHT_DISCOVERY);
                                        if (!iSushiWeightDiscovery.hasDiscovery(selected + "-" + finalSlot)) {
                                            iSushiWeightDiscovery.setDiscovery(selected + "-" + finalSlot, weightTracker.getWeights().get(finalSlot));
                                            discovery.set(stack.copy());
                                        }
                                    }
                                }
                            }
                            stack.set(SushiDataComponent.FOOD_WEIGHTS.get(), weightValues);
                            CompoundTag spicesNBT = new CompoundTag();
                            for (int i = 0; i < spices.getSlots(); i++) {
                                if (!spices.getStackInSlot(i).isEmpty()) {
                                    IFoodIngredient soy = FoodAPI.get().getIngredientFromItem(spices.getStackInSlot(i).getItem());
                                    if (soy.getIngredientConsumer().canConsume(soy, spices.getStackInSlot(i), 0)) {
                                        ItemStack remainingSpice = spices.getStackInSlot(i);
                                        soy.getIngredientConsumer().consume(soy, remainingSpice, 0);
                                        spices.setStackInSlot(i, remainingSpice);
                                        spicesNBT.putBoolean(soy.getName(), true);
                                    }
                                }
                            }
                            stack.set(SushiDataComponent.FOOD_SPICES.get(), spicesNBT);
                            FoodCompat.finishSushi(stack, qualityIngredients, player, ((RollerTile)(Object)this).getLevel());
                            Containers.dropItemStack(((RollerTile)(Object)this).getLevel(), ((RollerTile)(Object)this).getBlockPos().getX(), ((RollerTile)(Object)this).getBlockPos().getY(), ((RollerTile)(Object)this).getBlockPos().getZ(), stack);
                        }
                        if (player instanceof ServerPlayer && !discovery.get().isEmpty()) {
                            player.getData(SushiContent.AttachmentTypes.SUSHI_WEIGHT_DISCOVERY).requestUpdate((ServerPlayer) player, discovery.get());
                        }
                        ((RollerTile)(Object)this).markForUpdate();
                    }
                }
            });
        }
    }
}
