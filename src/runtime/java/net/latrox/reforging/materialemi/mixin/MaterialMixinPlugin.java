package net.latrox.reforging.materialemi.mixin;

import java.util.List;
import java.util.Set;
import net.latrox.reforging.materialemi.NativeRecipeClassGuard;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

/** Unknown cooking layouts disable their optional accessor instead of failing game startup. */
public final class MaterialMixinPlugin implements IMixinConfigPlugin {
    @Override public void onLoad(String mixinPackage) {}
    @Override public String getRefMapperConfig() { return null; }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        if (mixinClassName.endsWith(".CookingRecipeAccessor")) {
            return NativeRecipeClassGuard.COOKING.equals(targetClassName)
                    && NativeRecipeClassGuard.supports(NativeRecipeClassGuard.COOKING);
        }
        return true;
    }

    @Override public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {}
    @Override public List<String> getMixins() { return null; }
    @Override public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {}
    @Override public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {}
}
