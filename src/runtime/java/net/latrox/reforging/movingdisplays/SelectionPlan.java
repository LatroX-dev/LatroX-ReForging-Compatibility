package net.latrox.reforging.movingdisplays;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import net.minecraft.core.HolderSet;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Ingredient;
import net.p3pp3rf1y.sophisticatedcore.compat.recipeviewers.common.ClientRecipeHelper;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.p3pp3rf1y.sophisticatedcore.compat.recipeviewers.common.CraftingDisplayView;
import net.p3pp3rf1y.sophisticatedcore.compat.recipeviewers.common.IRecipeViewerCraftingSpecRecipe;

/** Only coordinates and validation inputs survive registration. Each hit builds
 * fresh holders and recipes, using current output and transfer components. */
public final class SelectionPlan {
    private final WeakReference<Object> owner;
    private final Row[] rows;
    private final int[] winners;

    public SelectionPlan() { this(null, null, null); }
    private SelectionPlan(Object catalog, Row[] rows, int[] winners) {
        this.owner = new WeakReference<>(catalog);
        this.rows = rows;
        this.winners = winners;
    }

    private record Row(WeakReference<Object> spec, WeakReference<Object> variants,
            List<?>[] base, ItemStack[] check, Object[] holders) {
        static Row snapshot(CraftingDisplayView view) {
            var spec = view.spec();
            int width = spec.baseIngredients().size();
            int count = view.variants().size();
            if (!"sophisticatedstorageinmotion".equals(spec.id().getNamespace())
                    || width < 1 || width > 9 || count > 100_000) return null;
            List<?>[] base = new List<?>[width];
            var inputs = new ArrayList<ItemStack>();
            for (var variant : view.variants()) {
                var slots = variant.inputs();
                for (int i = 0; i < width; ++i) {
                    var stack = i < slots.size() ? slots.get(i) : ItemStack.EMPTY;
                    if (stack != ItemStack.EMPTY) inputs.add(stack);
                    if (stack.isEmpty() && base[i] == null) {
                        base[i] = fallback(spec.baseIngredients().get(i));
                        if (base[i] == null) return null;
                    }
                }
            }
            var check = inputs.toArray(ItemStack[]::new);
            var holders = new Object[check.length];
            for (int i = 0; i < check.length; ++i) holders[i] = check[i].typeHolder();
            return new Row(new WeakReference<>(spec), new WeakReference<>(view.variants()), base, check, holders);
        }

        // An omitted shaped slot is represented by Core's singleton with an
        // empty item stream. Keep it distinct from every normal ingredient,
        // even a currently empty tag. Any other custom ingredient is dynamic.
        private static List<?> fallback(Ingredient ingredient) {
            if (!ingredient.isCustom()) return ingredient.getValues().stream().toList();
            return ingredient == ClientRecipeHelper.emptyDisplayIngredient() ? List.of(ingredient) : null;
        }

        // Preserve the ordered stream snapshot taken at registration. Direct sets
        // are immutable. Read a named tag's current list once in case it is rebound.
        // Other implementations may compute their stream dynamically.
        private static boolean matchesFallback(List<?> expected, Ingredient ingredient) {
            if (ingredient.isCustom()) {
                return expected.size() == 1 && expected.getFirst() == ingredient
                        && ingredient == ClientRecipeHelper.emptyDisplayIngredient();
            }
            var values = ingredient.getValues();
            if (values.getClass() == HolderSet.Named.class) {
                return expected.equals(((HolderSet.Named<?>) values).contents());
            }
            if (!(values instanceof HolderSet.Direct<?>)) return expected.equals(values.stream().toList());
            if (values.size() != expected.size()) return false;
            for (int i = 0; i < expected.size(); ++i) {
                if (!Objects.equals(expected.get(i), values.get(i))) return false;
            }
            return true;
        }

        boolean matches(CraftingDisplayView view) {
            var ingredients = view.spec().baseIngredients();
            if (!spec.refersTo(view.spec()) || ingredients.size() != base.length
                    || !variants.refersTo(view.variants())) return false;
            for (int i = 0; i < base.length; i++) {
                if (base[i] == null) continue;
                var ingredient = ingredients.get(i);
                if (!matchesFallback(base[i], ingredient)) return false;
            }
            // The checked view and variant records freeze both nested lists with
            // List.copyOf. Identical list identity therefore proves slot placement,
            // including absent and EMPTY slots. ItemStack itself remains mutable.
            // Its public typeHolder() maps empty stacks to AIR, so this also tests
            // changes across count zero. Component changes flow into fresh recipes.
            for (int i = 0; i < check.length; ++i) {
                if (check[i].typeHolder() != holders[i]) return false;
            }
            return true;
        }
    }

    public static SelectionPlan capture(Object catalog, List<CraftingDisplayView> views,
            List<RecipeHolder<CraftingRecipe>> chosen) {
        if (views.isEmpty() || chosen.isEmpty()) return null;
        var rows = new Row[views.size()];
        var winners = new int[2 * chosen.size()];
        int next = 0;
        for (int i = 0; i < rows.length; i++) {
            var view = views.get(i);
            rows[i] = Row.snapshot(view);
            if (rows[i] == null) return null;
            for (int j = 0; j < view.variants().size() && next < chosen.size(); j++) {
                if (!(chosen.get(next).value() instanceof IRecipeViewerCraftingSpecRecipe first)
                        || first.variants().size() != 1) return null;
                if (first.spec() == view.spec() && first.variants().getFirst() == view.variants().get(j)) {
                    winners[2 * next] = i;
                    winners[2 * next + 1] = j;
                    next++;
                }
            }
        }
        return next == chosen.size() ? new SelectionPlan(catalog, rows, winners) : null;
    }

    public List<RecipeHolder<CraftingRecipe>> replay(Object catalog, List<CraftingDisplayView> views) {
        return matches(catalog, views) ? materialize(views) : null;
    }

    private boolean matches(Object catalog, List<CraftingDisplayView> views) {
        if (rows == null || !owner.refersTo(catalog) || rows.length != views.size()) return false;
        for (int i = 0; i < rows.length; i++) if (!rows[i].matches(views.get(i))) return false;
        return true;
    }

    private List<RecipeHolder<CraftingRecipe>> materialize(List<CraftingDisplayView> views) {
        var entries = new ArrayList<RecipeHolder<CraftingRecipe>>(winners.length / 2);
        for (int i = 0; i < winners.length; i += 2) {
            var view = views.get(winners[i]);
            entries.add(view.spec().recipeHolder(view.variants().get(winners[i + 1])));
        }
        return List.copyOf(entries);
    }
}
