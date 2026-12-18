package net.latrox.reforging.fruitpack.mixin;

import java.util.Iterator;
import java.util.Set;
import java.util.function.Consumer;
import net.fabricmc.fabric.impl.resource.ResourceLoaderImpl;
import net.latrox.reforging.fruitpack.PackPair;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.repository.Pack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(ResourceLoaderImpl.class)
public abstract class BuiltinRegistration {
    @Redirect(method = "registerBuiltinResourcePacks", require = 1, allow = 1,
            at = @At(value = "INVOKE", target = "Ljava/util/Set;iterator()Ljava/util/Iterator;"))
    private static Iterator<?> reforging$selectMatchingType(Set<?> entries, PackType requested, Consumer<Pack> out) {
        return PackPair.select(entries, requested, entry -> {
            if (!(entry instanceof EntryAccess access)) return null;
            var pack = access.reforging$resources();
            if (!(pack instanceof PackTypeAccess typed) || !"fruitfulfun:farmersdelight".equals(pack.packId())) return null;
            return typed.reforging$packType();
        });
    }
}
