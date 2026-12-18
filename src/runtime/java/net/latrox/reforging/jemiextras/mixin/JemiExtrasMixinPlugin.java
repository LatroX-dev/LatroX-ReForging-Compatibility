package net.latrox.reforging.jemiextras.mixin;

import java.io.IOException;
import java.util.List;
import java.util.Set;
import net.neoforged.fml.loading.FMLEnvironment;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;
import org.spongepowered.asm.service.MixinService;

/**
 * Guards JEI 29.54 recipe-extras shims so they only apply on the client when PF-EMI is present
 * and lacks the corresponding JEI 29.54 widget methods natively.
 */
public final class JemiExtrasMixinPlugin implements IMixinConfigPlugin {
    @Override public void onLoad(String mixinPackage) {}
    @Override public String getRefMapperConfig() { return null; }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        if (!isClientDist()) {
            return false;
        }
        ClassNode target = loadClassNode(targetClassName);
        if (target == null) {
            return false;
        }
        String simple = mixinClassName.substring(mixinClassName.lastIndexOf('.') + 1);
        return switch (simple) {
            case "JemiExtrasCompat" ->
                classPresent("mezz.jei.api.gui.widgets.IDrawableWidget")
                        && classPresent("mezz.jei.api.gui.widgets.IRecipeWidgetTooltipCallback")
                        && !hasMethod(target, "addDrawableWidget");
            case "JemiTextCompat" ->
                classPresent("mezz.jei.api.gui.widgets.IDrawableWidget")
                        && classPresent("mezz.jei.api.gui.widgets.IRecipeWidgetTooltipCallback")
                        && !hasMethod(target, "setTooltip");
            case "JemiScrollGridCompat" ->
                classPresent("mezz.jei.api.gui.widgets.IScrollGridWidget")
                        && classPresent("mezz.jei.api.gui.widgets.ScrollbarVisibility")
                        && !hasMethod(target, "setSlots");
            default -> false;
        };
    }

    private static boolean isClientDist() {
        try {
            return FMLEnvironment.getDist().isClient();
        } catch (IllegalStateException ignored) {
            return false;
        }
    }

    private static boolean hasMethod(ClassNode node, String methodName) {
        return node.methods != null && node.methods.stream().anyMatch(m -> methodName.equals(m.name));
    }

    private static boolean classPresent(String className) {
        return loadClassNode(className) != null;
    }

    private static ClassNode loadClassNode(String className) {
        try {
            return MixinService.getService().getBytecodeProvider()
                    .getClassNode(className, true, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        } catch (ClassNotFoundException | IOException absent) {
            return null;
        }
    }

    @Override public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {}
    @Override public List<String> getMixins() { return null; }
    @Override public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {}
    @Override public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {}
}
