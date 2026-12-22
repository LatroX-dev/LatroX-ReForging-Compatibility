package net.latrox.reforging.resourcecompat.mixin;

import java.io.IOException;
import java.util.List;
import java.util.Set;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.fml.loading.FMLLoader;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;
import org.spongepowered.asm.service.MixinService;

/** Guards optional ReForging/ReSource compatibility mixins by target class, mod presence, and side. */
public final class ResourceCompatMixinPlugin implements IMixinConfigPlugin {
    @Override public void onLoad(String mixinPackage) {}
    @Override public String getRefMapperConfig() { return null; }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        String simple = mixinClassName.substring(mixinClassName.lastIndexOf('.') + 1);
        return switch (simple) {
            case "SawmillSawdustOutput" -> classPresent(targetClassName);
            case "BattlefieldLootDrops" -> classPresent(targetClassName);
            case "ServerOreCaneMixin", "OreCaneAgeMixin" -> hasMod("growable_ores");
            case "LithiumOreCaneMixin" -> hasMod("growable_ores") && classPresent(targetClassName);
            case "RefiningPickupMixin" ->
                hasMod("ftbic") && hasMod("resourceunified") && classPresent(targetClassName);
            case "JeiAlembicSilver" ->
                isClientDist()
                        && classPresent(targetClassName)
                        && classPresent("mezz.jei.api.recipe.category.IRecipeCategory");
            default -> false;
        };
    }

    private static boolean hasMod(String modId) {
        try {
            var mods = FMLLoader.getCurrent().getLoadingModList();
            return mods != null && mods.getModFileById(modId) != null;
        } catch (IllegalStateException unavailable) {
            return false;
        }
    }

    private static boolean isClientDist() {
        try {
            return FMLEnvironment.getDist().isClient();
        } catch (IllegalStateException ignored) {
            return false;
        }
    }

    private static boolean classPresent(String className) {
        try {
            return MixinService.getService().getBytecodeProvider()
                    .getClassNode(className, true, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES) != null;
        } catch (ClassNotFoundException | IOException absent) {
            return false;
        }
    }

    @Override public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {}
    @Override public List<String> getMixins() { return null; }
    @Override public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {}
    @Override public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {}
}
