package net.latrox.reforging.materialemi;

import com.google.gson.JsonElement;
import com.mojang.serialization.JsonOps;
import dev.emi.emi.api.recipe.EmiRecipe;
import dev.emi.emi.api.stack.EmiIngredient;
import dev.emi.emi.api.stack.EmiStack;
import dev.emi.emi.jemi.JemiRecipe;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.RegistryOps;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;

/** Exact native JEMI payload comparison for reviewed machine serializers, with native fallback. */
public final class MachineRecipeViews {
    private static volatile RecipeIndexBridge recipeIndex;

    private MachineRecipeViews() {}

    private record RecipeIndexBridge(MethodHandle getId, MethodHandle getRecipe) {}

    private static RecipeIndexBridge resolveRecipeIndex() {
        RecipeIndexBridge bridge = recipeIndex;
        if (bridge != null) return bridge;
        MethodHandles.Lookup lookup = MethodHandles.publicLookup();
        MethodType idType = MethodType.methodType(Identifier.class, Recipe.class);
        MethodType holderType = MethodType.methodType(RecipeHolder.class, Identifier.class);
        try {
            Class<?> emiPort = Class.forName("dev.emi.emi.EmiPort");
            bridge = new RecipeIndexBridge(
                    lookup.findStatic(emiPort, "getId", idType),
                    lookup.findStatic(emiPort, "getRecipe", holderType));
            recipeIndex = bridge;
            return bridge;
        } catch (ClassNotFoundException | NoSuchMethodException | IllegalAccessException ignored) {
            // Fall back to SEMI 1.1.24 ProxyRecipeManager.
        }
        try {
            Class<?> proxy = Class.forName("dev.emi.emi.runtime.ProxyRecipeManager");
            bridge = new RecipeIndexBridge(
                    lookup.findStatic(proxy, "getId", idType),
                    lookup.findStatic(proxy, "getRecipeEntry", holderType));
            recipeIndex = bridge;
            return bridge;
        } catch (ClassNotFoundException | NoSuchMethodException | IllegalAccessException missing) {
            throw new IllegalStateException("Neither PF-EMI EmiPort nor SEMI ProxyRecipeManager recipe lookup is available", missing);
        }
    }

    public static Identifier lookupRecipeId(Recipe<?> recipe) {
        try {
            return (Identifier) resolveRecipeIndex().getId().invokeExact(recipe);
        } catch (RuntimeException | Error error) {
            throw error;
        } catch (Throwable failure) {
            throw new IllegalStateException("EMI recipe ID lookup failed", failure);
        }
    }

    public static RecipeHolder<?> lookupRecipeHolder(Identifier id) {
        if (id == null) return null;
        try {
            return (RecipeHolder<?>) resolveRecipeIndex().getRecipe().invokeExact(id);
        } catch (RuntimeException | Error error) {
            throw error;
        } catch (Throwable failure) {
            throw new IllegalStateException("EMI recipe holder lookup failed", failure);
        }
    }

    public static Object signature(EmiRecipe recipe) {
        if (recipe.getClass() != JemiRecipe.class
                || !NativeRecipeClassGuard.supports(NativeRecipeClassGuard.JEMI)) return null;
        Object payload = ((JemiRecipe<?>) recipe).recipe;
        if (payload instanceof RecipeHolder<?> holder) payload = holder.value();
        if (!(payload instanceof Recipe<?>) || !MachineRecipePolicy.supportsClass(payload.getClass().getName())
                || Minecraft.getInstance().level == null) return null;
        return signature(recipe, RegistryOps.create(JsonOps.INSTANCE, Minecraft.getInstance().level.registryAccess()));
    }

    static Object signature(EmiRecipe recipe, RegistryOps<JsonElement> ops) {
        if (recipe.getClass() != JemiRecipe.class || !NativeRecipeClassGuard.supports(NativeRecipeClassGuard.JEMI)) return null;
        JemiRecipe<?> view = (JemiRecipe<?>) recipe;
        Object payload = view.recipe instanceof RecipeHolder<?> holder ? holder.value() : view.recipe;
        if (!(payload instanceof Recipe<?> nativeRecipe)
                || !MachineRecipePolicy.supportsClass(nativeRecipe.getClass().getName())
                || !NativeRecipeClassGuard.supports(nativeRecipe.getClass().getName())) return null;
        try {
            // Virtual or wrapped JEI displays must not borrow a different manager recipe's codec.
            var originalId = view.originalId;
            RecipeHolder<?> backing;
            if (originalId == null && view.recipe == nativeRecipe
                    && MachineRecipePolicy.supportsAnonymousPayload(nativeRecipe.getClass().getName())) {
                // Infinity's JEI categories pass RecipeHolder.value(), with no category ID.
                // Resolve the actual object through EMI's identity index, then verify it
                // against the current recipe map. Never infer a recipe from equal JSON.
                originalId = lookupRecipeId(nativeRecipe);
                backing = originalId == null ? null : lookupRecipeHolder(originalId);
            } else {
                backing = view.getBackingRecipe();
            }
            if (backing == null || backing.value() != nativeRecipe || view.category == null
                    || !backing.id().identifier().equals(originalId)) return null;
            if (view.recipe instanceof RecipeHolder<?> supplied && !supplied.id().equals(backing.id())) return null;
            JsonElement encoded = Recipe.CODEC.encodeStart(ops, nativeRecipe).result().orElse(null);
            if (encoded == null) return null;
            String key = MachineRecipePolicy.key(encoded, nativeRecipe.getClass().getName());
            if (key == null) return null;
            List<MachineRecipeSignature.Input> inputs = inputKeys(view.getInputs());
            List<MachineRecipeSignature.Input> catalysts = inputKeys(view.getCatalysts());
            List<MachineRecipeSignature.Stack> outputs = outputKeys(view.getOutputs());
            if (inputs == null || catalysts == null || outputs == null) return null;
            return new MachineRecipeSignature(view.getCategory(), view.getClass(), view.category.getClass(),
                    nativeRecipe.getClass(), key, inputs, catalysts, outputs, view.supportsRecipeTree(),
                    view.hideCraftable(), view.getDisplayWidth(), view.getDisplayHeight());
        } catch (RuntimeException unsupported) {
            // Missing codec context, an unrepresentable ingredient or an upstream API
            // mismatch retains the original view; it must never remove a recipe path.
            return null;
        }
    }

    static List<MachineRecipeSignature.Stack> outputKeys(List<EmiStack> outputs) {
        List<MachineRecipeSignature.Stack> result = new ArrayList<>();
        boolean actualOutput = false;
        for (EmiStack output : outputs) {
            var key = stackKey(output);
            if (key == null) return null;
            result.add(key);
            actualOutput |= output != EmiStack.EMPTY;
        }
        return actualOutput ? result : null;
    }

    static List<MachineRecipeSignature.Input> inputKeys(List<EmiIngredient> inputs) {
        List<MachineRecipeSignature.Input> result = new ArrayList<>();
        for (EmiIngredient ingredient : inputs) {
            if (ingredient.isEmpty() && ingredient != EmiStack.EMPTY) return null;
            HashSet<MachineRecipeSignature.Stack> alternatives = new HashSet<>();
            for (EmiStack item : ingredient.getEmiStacks()) {
                var key = stackKey(item);
                if (key == null) return null;
                alternatives.add(key);
            }
            if (alternatives.isEmpty()) return null;
            result.add(new MachineRecipeSignature.Input(ingredient.getAmount(),
                    Float.floatToRawIntBits(ingredient.getChance()), alternatives));
        }
        return result;
    }

    static MachineRecipeSignature.Stack stackKey(EmiStack stack) {
        // JEMI preserves unfilled optional output/catalyst slots as this immutable
        // native sentinel. Retain the slot in the key; do not erase empty-looking
        // custom stacks or conflate an absent secondary output with a real one.
        if (stack == EmiStack.EMPTY) return new MachineRecipeSignature.Stack(
                stack.getClass(), null, "emi:empty", 0, 0, null);
        if (stack.isEmpty() || !stack.getRemainder().isEmpty()) return null;
        return new MachineRecipeSignature.Stack(stack.getClass(), stack.getKey(), stack.getId().toString(),
                stack.getAmount(), Float.floatToRawIntBits(stack.getChance()), stack.getComponentChanges());
    }
}
