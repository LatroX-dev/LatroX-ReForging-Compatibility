package net.latrox.reforging.animalcompat.mixin;

import java.io.IOException;
import java.util.List;
import java.util.Set;
import net.latrox.reforging.animalcompat.AnimalTroughCompat;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;
import org.spongepowered.asm.service.MixinService;

/** Applies the Animal Weights / Smart Feeding Troughs mixin only when both mods and exact target methods exist. */
public final class AnimalTroughMixinPlugin implements IMixinConfigPlugin {
    private static final String IS_TROUGH_NAME = "isFeedingTroughWithFood";
    private static final String IS_TROUGH_DESC =
        "(Lnet/minecraft/world/entity/animal/Animal;Lnet/minecraft/world/level/block/entity/BlockEntity;)Z";
    private static final String EAT_TROUGH_NAME = "eatFromFeedingTrough";
    private static final String EAT_TROUGH_DESC =
        "(Lnet/minecraft/world/entity/animal/Animal;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;)V";

    @Override
    public boolean shouldApplyMixin(String target, String mixin) {
        return AnimalTroughCompat.supported() && hasExpectedMethods(target);
    }

    private static boolean hasExpectedMethods(String className) {
        try {
            ClassNode node = MixinService.getService().getBytecodeProvider()
                .getClassNode(className, true, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            if (node == null || node.methods == null) {
                return false;
            }
            boolean hasCheck = false;
            boolean hasEat = false;
            for (MethodNode method : node.methods) {
                if (IS_TROUGH_NAME.equals(method.name) && IS_TROUGH_DESC.equals(method.desc)) {
                    hasCheck = true;
                } else if (EAT_TROUGH_NAME.equals(method.name) && EAT_TROUGH_DESC.equals(method.desc)) {
                    hasEat = true;
                }
            }
            return hasCheck && hasEat;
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
