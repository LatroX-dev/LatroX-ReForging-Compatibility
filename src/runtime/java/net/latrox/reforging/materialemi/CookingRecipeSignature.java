package net.latrox.reforging.materialemi;

import java.util.Set;

/** Cooking view identity: XP and processing time intentionally do not split equivalent cards. */
public record CookingRecipeSignature(Object category, Class<?> recipeType, Input input, Stack output,
        int fuelMultiplier, boolean infiniteBurn) {
    public record Input(long amount, int chanceBits, Set<Stack> alternatives) {
        public Input { alternatives = Set.copyOf(alternatives); }
    }

    // Components are the immutable native DataComponentPatch in production. Keeping
    // this value type independent of client initialization permits isolated checks.
    public record Stack(String item, long amount, int chanceBits, Object components) {}
}
