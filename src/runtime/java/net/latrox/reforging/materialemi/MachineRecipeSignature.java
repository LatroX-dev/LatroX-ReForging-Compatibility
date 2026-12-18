package net.latrox.reforging.materialemi;

import java.util.List;
import java.util.Set;

/** Native encoded machine state plus every visible input, catalyst and output property. */
public record MachineRecipeSignature(Object category, Class<?> viewerClass, Class<?> categoryClass,
        Class<?> recipeClass, String payload, List<Input> inputs, List<Input> catalysts, List<Stack> outputs,
        boolean supportsTree, boolean hideCraftable, int width, int height) {
    public MachineRecipeSignature {
        inputs = List.copyOf(inputs); catalysts = List.copyOf(catalysts); outputs = List.copyOf(outputs);
    }

    public record Input(long amount, int chanceBits, Set<Stack> alternatives) {
        public Input { alternatives = Set.copyOf(alternatives); }
    }

    public record Stack(Class<?> stackClass, Object key, String id, long amount, int chanceBits, Object components) {}
}
