package net.latrox.reforging.resourcecompat.mixin;

import java.io.InputStream;
import java.util.zip.ZipEntry;
import net.latrox.reforging.resourcecompat.PackAssetPaths;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.FilePackResources;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.IoSupplier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(FilePackResources.class)
public abstract class PackAssetPathMixin implements PackResources {
    @Redirect(method = "listResources", at = @At(value = "INVOKE",
            target = "Ljava/util/zip/ZipEntry;getName()Ljava/lang/String;", remap = false))
    private String reforging$canonicalPath(ZipEntry entry) {
        return PackAssetPaths.listed(this, entry);
    }

    @Inject(method = "getResource(Lnet/minecraft/server/packs/PackType;Lnet/minecraft/resources/Identifier;)Lnet/minecraft/server/packs/resources/IoSupplier;",
            at = @At("RETURN"), cancellable = true)
    private void reforging$openAlias(PackType type, Identifier id,
            CallbackInfoReturnable<IoSupplier<InputStream>> result) {
        if (type != PackType.CLIENT_RESOURCES || result.getReturnValue() != null) return;
        var source = PackAssetPaths.lookup(this, id);
        if (source != null) result.setReturnValue(source);
    }
}
