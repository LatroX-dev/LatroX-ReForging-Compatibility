package net.latrox.reforging.resourcecompat.mixin;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** Keeps HexTale's Alembic JEI/EMI rotating silver input aligned with ReSource's canonical silver ingot. */
@Pseudo
@Mixin(targets = "com.pockyl.hextale.compat.jei.HextaleJeiPlugin", remap = false)
abstract class JeiAlembicSilver {
    @Unique
    private static final Identifier REFORGING$CANONICAL_SILVER = Identifier.parse("resourceunified:silver_ingot");
    @Unique
    private static final Set<Identifier> REFORGING$BOILING_SILVER = Set.of(
            REFORGING$CANONICAL_SILVER,
            Identifier.parse("ftbic:silver_ingot"),
            Identifier.parse("infinity_nexus_mod:silver_ingot"),
            Identifier.parse("mekmm:ingot_silver"),
            Identifier.parse("occultism:silver_ingot"));

    @ModifyArg(
            method = "registerRecipes",
            at = @At(
                    value = "INVOKE",
                    target = "Lcom/pockyl/hextale/compat/jei/BoilingCategory$Recipe;<init>(Ljava/util/List;)V"),
            index = 0)
    private List<ItemStack> reforging$boilingChoices(List<ItemStack> inputs) {
        var canonical = BuiltInRegistries.ITEM.getOptional(REFORGING$CANONICAL_SILVER);
        if (canonical.isEmpty()) return inputs;
        var choices = new ArrayList<ItemStack>(inputs.size());
        boolean found = false;
        for (var input : inputs) {
            if (input.getCount() == 1 && input.getComponentsPatch().isEmpty()
                    && REFORGING$BOILING_SILVER.contains(BuiltInRegistries.ITEM.getKey(input.getItem()))) {
                if (!found) choices.add(new ItemStack(canonical.get()));
                found = true;
            } else {
                choices.add(input);
            }
        }
        return found ? choices : inputs;
    }
}
