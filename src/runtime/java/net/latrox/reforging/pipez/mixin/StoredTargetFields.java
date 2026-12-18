package net.latrox.reforging.pipez.mixin;

import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(targets = "de.maxhenkel.pipez.GasFilter$ChemicalTagData", remap = false)
public interface StoredTargetFields {
    @Accessor("location") Identifier reforgingPipez$id();
    @Invoker("isSingle") boolean reforgingPipez$single();
}
