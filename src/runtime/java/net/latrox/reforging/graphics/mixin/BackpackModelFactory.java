package net.latrox.reforging.graphics.mixin;

import net.minecraft.server.packs.resources.ResourceManager;
import net.p3pp3rf1y.sophisticatedbackpacks.backpack.BackpackShapes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.gen.Invoker;

@Pseudo
@Mixin(targets = "net.p3pp3rf1y.sophisticatedbackpacks.backpack.BackpackShapes", remap = false)
public interface BackpackModelFactory {
    @Invoker(value = "createDefaultShapeProvider", remap = false)
    static BackpackShapes.IShapeProvider reforging$load(ResourceManager resources) {
        throw new AssertionError();
    }
}
