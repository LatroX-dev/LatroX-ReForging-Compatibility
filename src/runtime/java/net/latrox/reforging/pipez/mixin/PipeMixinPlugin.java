package net.latrox.reforging.pipez.mixin;

import java.io.IOException;
import java.util.List;
import java.util.Set;
import net.latrox.reforging.pipez.PipeCompat;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;
import org.spongepowered.asm.service.MixinService;

/** Applies Pipez-Mekanism chemical bridge mixins only when the exact reviewed builds and targets are present. */
public final class PipeMixinPlugin implements IMixinConfigPlugin {
    @Override
    public boolean shouldApplyMixin(String target, String mixin) {
        return PipeCompat.supported() && classPresent(target);
    }

    private static boolean classPresent(String className) {
        try {
            return MixinService.getService().getBytecodeProvider()
                    .getClassNode(className, true, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES) != null;
        } catch (ClassNotFoundException | IOException absent) {
            return false;
        }
    }

    @Override public void onLoad(String name) {}
    @Override public String getRefMapperConfig() { return null; }
    @Override public void acceptTargets(Set<String> mine, Set<String> others) {}
    @Override public List<String> getMixins() { return null; }
    @Override public void preApply(String name, ClassNode target, String mixin, IMixinInfo info) {}
    @Override public void postApply(String name, ClassNode target, String mixin, IMixinInfo info) {}
}
