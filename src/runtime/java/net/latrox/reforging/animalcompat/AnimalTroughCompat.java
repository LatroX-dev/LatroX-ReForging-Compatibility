package net.latrox.reforging.animalcompat;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.Container;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLLoader;
import net.neoforged.fml.loading.LoadingModList;

/** Optional guarded bridge connecting Animal Weights trough grazing checks to Smart Feeding Troughs. */
@Mod("reforging_animal_compat")
public final class AnimalTroughCompat {
    public static final String ANIMAL_FEEDING_TROUGH_ID = "animal_feeding_trough:feeding_trough";
    public static final String SMART_FEEDING_TROUGH_ID = "smartfeedingtroughs:smart_trough";

    public AnimalTroughCompat() {
    }

    public static boolean supported() {
        final LoadingModList mods;
        try {
            mods = FMLLoader.getCurrent().getLoadingModList();
        } catch (IllegalStateException unavailable) {
            return false;
        }
        if (mods == null) {
            return false;
        }
        return mods.getMods().stream().anyMatch(m -> m.getModId().equals("animalweights"))
            && mods.getMods().stream().anyMatch(m -> m.getModId().equals("smartfeedingtroughs"));
    }

    public static boolean isSupportedTroughId(String id) {
        return ANIMAL_FEEDING_TROUGH_ID.equals(id) || SMART_FEEDING_TROUGH_ID.equals(id);
    }

    public static int findMatchingFoodSlot(Animal animal, Container container) {
        int size = container.getContainerSize();
        for (int slot = 0; slot < size; slot++) {
            ItemStack stack = container.getItem(slot);
            if (!stack.isEmpty() && animal.isFood(stack)) {
                return slot;
            }
        }
        return -1;
    }

    public static boolean isTroughWithFood(Animal animal, BlockEntity blockEntity) {
        if (!(blockEntity instanceof Container container)) {
            return false;
        }
        Identifier key = BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(blockEntity.getType());
        if (key == null || !isSupportedTroughId(key.toString())) {
            return false;
        }
        return findMatchingFoodSlot(animal, container) >= 0;
    }

    public static void consumeFood(Animal animal, Level level, BlockPos pos) {
        BlockEntity blockEntity = level.getBlockEntity(pos);
        if (!(blockEntity instanceof Container container)) {
            return;
        }
        Identifier key = BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(blockEntity.getType());
        if (key == null || !isSupportedTroughId(key.toString())) {
            return;
        }
        int slot = findMatchingFoodSlot(animal, container);
        if (slot >= 0) {
            container.removeItem(slot, 1);
        }
    }
}
