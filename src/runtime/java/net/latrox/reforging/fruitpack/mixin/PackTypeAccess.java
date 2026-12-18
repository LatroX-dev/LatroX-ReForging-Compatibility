package net.latrox.reforging.fruitpack.mixin;

import net.fabricmc.fabric.impl.resource.pack.ModNioPackResources;
import net.minecraft.server.packs.PackType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(ModNioPackResources.class)
public interface PackTypeAccess {
    @Accessor("type") PackType reforging$packType();
}
