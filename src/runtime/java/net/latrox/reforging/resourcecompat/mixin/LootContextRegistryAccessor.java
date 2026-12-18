package net.latrox.reforging.resourcecompat.mixin;

import com.google.common.collect.BiMap;
import net.minecraft.resources.Identifier;
import net.minecraft.util.context.ContextKeySet;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The loot context codec is backed by this single bidirectional map. */
@Mixin(LootContextParamSets.class)
public interface LootContextRegistryAccessor {
    @Accessor(value = "REGISTRY", remap = false)
    static BiMap<Identifier, ContextKeySet> reforging$contexts() {
        throw new AssertionError("Loot context accessor was not transformed");
    }
}
