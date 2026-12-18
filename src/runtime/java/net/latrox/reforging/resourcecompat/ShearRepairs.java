package net.latrox.reforging.resourcecompat;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.HolderSet;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.enchantment.Repairable;
import net.neoforged.neoforge.event.ModifyDefaultComponentsEvent;

/** Botania manasteel and elementium shears declare direct repair items rather than a tag. */
final class ShearRepairs {
    private ShearRepairs() {}

    static void addLegacyMaterials(ModifyDefaultComponentsEvent event) {
        var items = BuiltInRegistries.ITEM;
        for (String tool : List.of("manasteel_shears", "elementium_shears")) {
            items.get(Identifier.fromNamespaceAndPath("botania", tool)).ifPresent(shears ->
                event.modify(shears.value(), (components, context, item) -> {
                    Repairable repair = components.get(DataComponents.REPAIRABLE);
                    if (repair == null || repair.items().unwrapKey().isPresent()) return;
                    var original = repair.items().unwrap().right();
                    if (original.isEmpty()) return;
                    var materials = new ArrayList<>(original.get());
                    for (String metal : List.of("manasteel_ingot", "elementium_ingot")) {
                        var provider = items.get(Identifier.fromNamespaceAndPath("botania", metal));
                        if (provider.isEmpty() || !materials.contains(provider.get())) continue;
                        var unified = items.get(Identifier.fromNamespaceAndPath("resourceunified", metal));
                        unified.filter(holder -> !materials.contains(holder)).ifPresent(materials::add);
                    }
                    if (materials.size() != original.get().size()) {
                        components.set(DataComponents.REPAIRABLE, new Repairable(HolderSet.direct(materials)));
                    }
                }));
        }
    }
}
