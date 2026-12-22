package net.latrox.reforging.pipez;

import de.maxhenkel.pipez.corelib.tag.SingleElementTag;
import de.maxhenkel.pipez.corelib.tag.Tag;
import de.maxhenkel.pipez.utils.ChemicalTag;
import java.util.List;
import mekanism.api.MekanismAPI;
import mekanism.api.chemical.Chemical;
import mekanism.api.chemical.ChemicalResource;
import mekanism.api.chemical.ChemicalStack;
import net.minecraft.core.Holder;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;

public final class ChemicalTargets {
    private ChemicalTargets() {}

    public static Tag<Chemical> named(boolean single, Identifier id) {
        var registry = MekanismAPI.CHEMICAL_REGISTRY;
        if (!single) {
            var key = TagKey.create(registry.key(), id);
            var holders = registry.get(key);
            if (holders.isPresent()) return new ChemicalTag(holders.get(), id);

            // Pipez encodes named filters only for ChemicalTag instances. In the reviewed
            // build its constructor just stores the holder set. Override both readers
            // for a missing set and resolve the key again after a data pack reload.
            return new ChemicalTag(null, id) {
                @Override public boolean contains(Chemical value) {
                    return registry.get(key).map(set -> set.contains(ChemicalResource.of(value).typeHolder()))
                            .orElse(false);
                }

                @Override public List<Chemical> getAll() {
                    return registry.get(key).map(set -> set.stream().map(Holder::value).toList())
                            .orElseGet(List::of);
                }
            };
        }
        // The defaulted registry would resolve an unknown ID to the empty chemical.
        if (registry.containsKey(id)) return new SingleElementTag<>(id, registry.getValue(id));
        // Pipez writes the original name back via SingleElementTag.getName(). A missing optional
        // chemical must match nothing, including Mekanism's empty sentinel.
        return new SingleElementTag<Chemical>(id, ChemicalStack.EMPTY.getChemical()) {
            @Override public boolean contains(Chemical value) { return false; }
            @Override public List<Chemical> getAll() { return List.of(); }
        };
    }
}
