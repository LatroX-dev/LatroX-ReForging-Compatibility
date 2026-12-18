package net.latrox.reforging.resourcecompat.bridge;

import java.util.List;
import java.util.Set;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

/** Keep each original plugin's decisions. Native names need no fallback mapping file. */
public abstract class NativePlugin implements IMixinConfigPlugin {
    private final IMixinConfigPlugin original;
    private final String undeclared;

    private NativePlugin(String name, String undeclared) {
        this.undeclared = undeclared;
        try {
            original = Class.forName(name, true, getClass().getClassLoader())
                    .asSubclass(IMixinConfigPlugin.class).getConstructor().newInstance();
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Pinned Mixin plugin not available: " + name, e);
        }
    }

    public static final class Iris extends NativePlugin {
        public Iris() { super("net.irisshaders.iris.mixin.IrisMixinPlugin", "iris.refmap.json"); }
    }

    public static final class ModularBees extends NativePlugin {
        public ModularBees() { super("com.glodblock.github.modularbees.mixins.MBMixinConfig", ""); }
    }

    public String getRefMapperConfig() {
        String fallback = original.getRefMapperConfig();
        return undeclared.equals(fallback) ? null : fallback;
    }
    public void onLoad(String name) { original.onLoad(name); }
    public boolean shouldApplyMixin(String target, String mixin) { return original.shouldApplyMixin(target, mixin); }
    public void acceptTargets(Set<String> own, Set<String> other) { original.acceptTargets(own, other); }
    public List<String> getMixins() { return original.getMixins(); }
    public void preApply(String target, ClassNode node, String mixin, IMixinInfo info) {
        original.preApply(target, node, mixin, info);
    }
    public void postApply(String target, ClassNode node, String mixin, IMixinInfo info) {
        original.postApply(target, node, mixin, info);
    }
}
