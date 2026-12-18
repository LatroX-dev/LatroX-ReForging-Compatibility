package net.latrox.reforging.resourcecompat.mixin;

import de.larsensmods.jeiworldgen.config.ConfigManager;
import java.util.Arrays;
import java.util.Map;
import java.util.Set;
import mezz.jei.api.registration.IRecipeRegistration;
import net.latrox.reforging.resourcecompat.RelativeOrePlacements;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** JEI's information pages need no fabricated graph coordinates or extra packets. */
@Pseudo
@Mixin(targets = "de.larsensmods.jeiworldgen.jei.JEIWGPlugin", remap = false)
public abstract class WorldgenHeightmapInfoMixin {
    @Inject(method = "registerRecipes(Lmezz/jei/api/registration/IRecipeRegistration;)V",
            at = @At("RETURN"), require = 0, remap = false)
    private void reforging$heightmapPages(IRecipeRegistration registration, CallbackInfo ci) {
        var minecraft = Minecraft.getInstance();
        var connection = minecraft.getConnection();
        if (connection == null) return;
        var local = minecraft.getSingleplayerServer();
        Map<RelativeOrePlacements.Origin, Set<Identifier>> rows = local == null
                ? RelativeOrePlacements.defaults(connection.registryAccess().lookupOrThrow(Registries.BIOME))
                : RelativeOrePlacements.local(local);
        var hidden = Arrays.asList(ConfigManager.getConfig().hiddenBlocks());
        int entries = 0;
        int placements = 0;
        for (var entry : rows.entrySet()) {
            var origin = entry.getKey();
            if (hidden.contains(origin.item().toString())) continue;
            var text = Component.literal(local == null
                    ? "Mod defaults\nServer data packs can change these placements.\n\n"
                    : "World generation\n\n");
            text.append(origin.surface().equals("OCEAN_FLOOR_WG")
                    ? "Local ground height during generation"
                    : "Ocean floor height");
            text.append("\nReference Y is the first position above solid terrain.");
            if (origin.lower() == 0 && origin.upper() == 0) text.append("\nStarts at reference Y.");
            else text.append("\nStart offset from reference Y is " + origin.lower() + " to " + origin.upper() + " blocks.");
            text.append("\nActual deposits can extend beyond the start position.\n\nBiomes");
            for (var biome : new java.util.TreeSet<>(entry.getValue())) {
                text.append("\n").append(Component.translatableWithFallback(biome.toLanguageKey("biome"), biome.toString()));
            }
            registration.addItemStackInfo(new ItemStack(BuiltInRegistries.ITEM.getValue(origin.item())), text);
            entries++;
            placements += entry.getValue().size();
        }
        LoggerFactory.getLogger("ReForgingRelativeOres").info(
                "Registered {} JEI terrain-relative entries for {} biome placements from {}",
                entries, placements,
                local == null ? "mod defaults" : "the current integrated server");
    }
}
