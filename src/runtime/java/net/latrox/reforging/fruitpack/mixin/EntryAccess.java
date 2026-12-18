package net.latrox.reforging.fruitpack.mixin;

import net.fabricmc.fabric.impl.resource.pack.ModNioPackResources;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(targets = "net.fabricmc.fabric.impl.resource.ResourceLoaderImpl$BuiltinPackResourcesEntry")
public interface EntryAccess {
    @Accessor("packResources") ModNioPackResources reforging$resources();
}
