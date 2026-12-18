package net.latrox.reforging.resourcecompat.mixin;

import java.io.InputStream;
import net.latrox.reforging.resourcecompat.AssetRepairs;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.resources.FallbackResourceManager;
import net.minecraft.server.packs.resources.IoSupplier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** Keep pack selection, metadata, stream lifetime tracking and user overrides intact. */
@Mixin(FallbackResourceManager.class)
public abstract class AssetResourceMixin {
    @ModifyArg(method = "createResource", index = 2,
            at = @At(value = "INVOKE", target = "Lnet/minecraft/server/packs/resources/FallbackResourceManager;wrapForDebug(Lnet/minecraft/resources/Identifier;Lnet/minecraft/server/packs/PackResources;Lnet/minecraft/server/packs/resources/IoSupplier;)Lnet/minecraft/server/packs/resources/IoSupplier;"))
    private static IoSupplier<InputStream> reforging$repairOriginal(Identifier id, PackResources pack,
                                                                  IoSupplier<InputStream> original) {
        return AssetRepairs.wrap(id, pack.packId(), original);
    }
}
