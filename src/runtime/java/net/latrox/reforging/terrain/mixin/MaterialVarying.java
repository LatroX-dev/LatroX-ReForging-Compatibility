package net.latrox.reforging.terrain.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.latrox.reforging.terrain.MaterialInterface;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(targets = "net.caffeinemc.mods.sodium.client.gl.shader.ShaderLoader", remap = false)
public abstract class MaterialVarying {
    @ModifyExpressionValue(method = "getShaderSource", require = 1, allow = 1,
            at = @At(value = "INVOKE", target = "Lorg/apache/commons/io/IOUtils;toString(Ljava/io/InputStream;Ljava/nio/charset/Charset;)Ljava/lang/String;"))
    private static String reforging$guardTerrainVarying(String source, Identifier name) {
        return MaterialInterface.select(name.toString(), source);
    }
}
