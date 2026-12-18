package net.latrox.reforging.resourcecompat.mixin;

import de.larsensmods.jeiworldgen.mixin.CompositeEntryBaseAccessor;
import de.larsensmods.jeiworldgen.mixin.LootItemAccessor;
import de.larsensmods.jeiworldgen.mixin.LootPoolEntryContainerAccessor;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.level.storage.loot.entries.EntryGroup;
import net.minecraft.world.level.storage.loot.entries.LootItem;
import net.minecraft.world.level.storage.loot.entries.LootPoolEntryContainer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** JEI Worldgen enumerates possible drops, not their probabilities or execution order. */
@Pseudo
@Mixin(targets = "de.larsensmods.jeiworldgen.util.LootDataBuilder", remap = false)
public abstract class WorldgenGroupMixin {
    @ModifyVariable(method = "unwrapLootEntry(Ljava/util/List;)Ljava/util/Set;", at = @At("HEAD"),
            argsOnly = true, ordinal = 0, require = 0, remap = false)
    private static List<LootPoolEntryContainer> reforging$gemVeinOutcomes(List<LootPoolEntryContainer> entries) {
        if (entries.size() != 2 || !(entries.getFirst() instanceof LootItemAccessor ore)
                || !(entries.getLast() instanceof EntryGroup group)) return entries;
        var key = ore.jeiwg$item().unwrapKey();
        if (key.isEmpty()) return entries;
        var id = key.get().identifier();
        if (!id.getNamespace().equals("jewelry")
                || !(id.getPath().equals("gem_vein") || id.getPath().equals("deepslate_gem_vein"))) return entries;

        if (!(group instanceof CompositeEntryBaseAccessor composite)
                || !(group instanceof LootPoolEntryContainerAccessor conditions)
                || !conditions.jeiwg$conditions().isEmpty()) return entries;
        var children = composite.jeiwg$children();
        if (children.isEmpty()) return entries;
        for (var child : children) {
            if (!(child instanceof LootItem) || !(child instanceof LootPoolEntryContainerAccessor item)
                    || !item.jeiwg$conditions().isEmpty()) return entries;
        }
        // Keep the actual silk-touch branch and each child's native bonus functions.
        // Never modify the group, loot pools or their choice of one weighted outcome.
        var outcomes = new ArrayList<LootPoolEntryContainer>(children.size() + 1);
        outcomes.add(entries.getFirst());
        outcomes.addAll(children);
        return outcomes;
    }
}
