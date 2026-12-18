// SPDX-License-Identifier: MIT
// Adapted selected methods: Sushi Go Crafting by Buuz135, Copyright (c) 2018.
// ReForging integration Copyright (c) 2026 LatroX. See THIRD_PARTY_NOTICES.txt.
package net.latrox.reforging.sushi.mixin;

import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import net.latrox.reforging.sushi.FoodCompat;
import com.buuz135.sushigocrafting.api.impl.FoodAPI;
import com.buuz135.sushigocrafting.item.AmountItem;
import com.buuz135.sushigocrafting.proxy.SushiContent;
import com.buuz135.sushigocrafting.recipe.CuttingBoardRecipe;
import com.hrznstudio.titanium.annotation.Save;
import com.hrznstudio.titanium.block.tile.ActiveTile;
import com.hrznstudio.titanium.component.inventory.InventoryComponent;
import com.hrznstudio.titanium.util.RecipeUtil;
import com.hrznstudio.titanium.util.TagUtil;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.items.ItemHandlerHelper;
import com.buuz135.sushigocrafting.tile.machinery.CuttingBoardTile;

@Mixin(value = CuttingBoardTile.class, remap = false)
public abstract class CuttingBoardMixin {

    // Queue the slot update with the block change so a new board exists before its contents arrive.
    // The default packet uses getUpdateTag, including the TitaniumData wrapper that loadAdditional reads.
    public ClientboundBlockEntityDataPacket getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create((CuttingBoardTile)(Object)this);
    }

    @Shadow @Final private InventoryComponent<CuttingBoardTile> input;
    @Shadow private int click;
    @Shadow public static TagKey<Item> KNIFE;
    @Shadow private boolean accepts(ItemStack stack) { throw new AssertionError(); }
    @Inject(method = "<init>", at = @At("RETURN"), require = 1)
    private void reforging$watchInput(CallbackInfo ci) {
        CuttingBoardTile board = (CuttingBoardTile)(Object)this;
        var previous = input.getOnSlotChanged();
        input.setOnSlotChanged((stack, slot) -> {
            previous.accept(stack, slot);
            var level = board.getLevel();
            if (slot == 0 && level != null && !level.isClientSide() && !board.isRemoved()) {
                board.markForUpdate();
            }
        });
    }

    @Inject(method = "<clinit>", at = @At("RETURN"), require = 1)
    private static void reforging$knife(CallbackInfo ci) {
        KNIFE = TagUtil.getItemTag(Identifier.fromNamespaceAndPath("c", "tools/knives"));
    }
    @Inject(method = "onActivated", at = @At("HEAD"), cancellable = true, require = 1)
    private void reforging$activateHook(Player player, InteractionHand hand, Direction face, double x, double y, double z, CallbackInfoReturnable<InteractionResult> cir) {
        cir.setReturnValue(reforging$activate(player, hand, face, x, y, z));
    }
    @Unique
    private InteractionResult reforging$activate(Player player, InteractionHand hand, Direction facing, double hitX, double hitY, double hitZ) {
        if (((CuttingBoardTile)(Object)this).getLevel().isClientSide()) return InteractionResult.SUCCESS;
        ItemStack stack = player.getItemInHand(hand);
        if (!stack.isEmpty()) {
            if (!this.input.getStackInSlot(0).isEmpty() && TagUtil.hasTag(BuiltInRegistries.ITEM, stack.getItem(), KNIFE)) {
                ++click;
                if (click > 5) {
                    for (CuttingBoardRecipe recipe : RecipeUtil.getRecipes(((CuttingBoardTile)(Object)this).getLevel(), ((RecipeType<CuttingBoardRecipe>) SushiContent.RecipeTypes.CUTTING_BOARD.get()))) {
                        if (recipe.getInput().test(this.input.getStackInSlot(0))) {
                            Item item = FoodAPI.get().getIngredientFromName(recipe.getIngredient()).getItem();
                            if (item instanceof AmountItem) {
                                ItemHandlerHelper.giveItemToPlayer(player, FoodCompat.preserve(((AmountItem) item).random(player, ((CuttingBoardTile)(Object)this).getLevel()), this.input.getStackInSlot(0)));
                            } else {
                                ItemHandlerHelper.giveItemToPlayer(player, FoodCompat.preserve(new ItemStack(item), this.input.getStackInSlot(0)));
                            }
                            ItemStack remaining = this.input.getStackInSlot(0);
                            remaining.shrink(1);
                            this.input.setStackInSlot(0, remaining);
                            ((CuttingBoardTile)(Object)this).setChanged();
                            break;
                        }
                    }
                    click = 0;
                }
                ((CuttingBoardTile)(Object)this).syncObject(click);
                return InteractionResult.SUCCESS;
            } else if (this.input.getStackInSlot(0).isEmpty() && accepts(stack)) {
                ItemStack remainder = this.input.insertItem(0, stack.copy(), false);
                player.setItemInHand(hand, remainder);
                ((CuttingBoardTile)(Object)this).setChanged();
                return InteractionResult.SUCCESS;
            }
        } else if (player.isShiftKeyDown()) {
            ItemStack inserted = this.input.getStackInSlot(0).copy();
            this.input.setStackInSlot(0, ItemStack.EMPTY);
            ItemHandlerHelper.giveItemToPlayer(player, inserted);
            return InteractionResult.SUCCESS;
        }
        return InteractionResult.FAIL;
    }
}
