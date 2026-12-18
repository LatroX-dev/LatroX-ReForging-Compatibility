package net.latrox.reforging.movingdisplays;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import net.minecraft.world.item.ItemStack;
import net.p3pp3rf1y.sophisticatedcore.compat.recipeviewers.common.CraftingDisplayVariant;
import net.p3pp3rf1y.sophisticatedcore.compat.recipeviewers.common.CraftingDisplayView;

/** Discard only variants that would lose the upstream first-wins comparison.
 * No stacks, display lists or derived keys survive a query. */
public final class Representatives {
    private Representatives() {}

    public static List<CraftingDisplayView> select(List<CraftingDisplayView> displays) {
        ArrayList<CraftingDisplayView> changed = null;
        int index = 0;
        for (var view : displays) {
            var selected = compact(view);
            if (selected != view) {
                if (changed == null) changed = new ArrayList<>(displays);
                changed.set(index, selected);
            }
            index++;
        }
        return changed == null ? displays : List.copyOf(changed);
    }

    private static CraftingDisplayView compact(CraftingDisplayView view) {
        var spec = view.spec();
        var rows = view.variants();
        if (rows.size() < 2 || !"sophisticatedstorageinmotion".equals(spec.id().getNamespace())) return view;
        var base = spec.baseIngredients();
        int size = base.size();
        if (size == 0 || size > 9) return view;
        var seen = new HashSet<List<?>>();
        var first = new ArrayList<CraftingDisplayVariant>();
        for (var row : rows) {
            // One spec has one holder ID. Upstream makes a *default* stack for each
            // Ingredient.items() entry, even for a component-bearing input. Both
            // single-stack ingredient factories expose precisely that item's holder.
            // A null slot means this spec's original base ingredient, never a wildcard.
            Object[] slots = new Object[size];
            var inputs = row.inputs();
            for (int i = 0; i < size; i++) {
                ItemStack input = i < inputs.size() ? inputs.get(i) : ItemStack.EMPTY;
                if (!input.isEmpty()) slots[i] = input.typeHolder();
                else if (base.get(i).isCustom()) return view;
            }
            if (seen.add(Arrays.asList(slots))) first.add(row);
        }
        return first.size() == rows.size() ? view : new CraftingDisplayView(spec, List.copyOf(first));
    }
}
