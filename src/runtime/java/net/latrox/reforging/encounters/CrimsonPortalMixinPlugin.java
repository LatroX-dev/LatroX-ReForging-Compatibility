package net.latrox.reforging.encounters;

import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

/** Reviewed Thaumaturge 1.1.0 portal helpers; no Minecraft class initialization. */
public final class CrimsonPortalMixinPlugin implements IMixinConfigPlugin {
    public static final String TARGET = "com.leclowndu93150.thaumaturge.content.entity.EntityCultistPortalLesser";
    public static final String EXPECTED_SHA256 = "76d2d20745c6ca68af2839f38fa262f7ac399ec4be4552a513a81a14e1110b33";

    public static void verifyOriginal(byte[] bytes) {
        final String actual;
        try {
            actual = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
        if (!EXPECTED_SHA256.equals(actual)) {
            throw new IllegalStateException("ReForging Crimson Cult compatibility requires a reviewed "
                    + "Lesser Portal implementation. Native class changed (SHA-256 " + actual
                    + "); update/review this Companion fix before updating Thaumaturge.");
        }
    }

    @Override public boolean shouldApplyMixin(String target, String mixin) {
        if (!TARGET.equals(target)) throw new IllegalStateException("Unexpected Crimson Cult target " + target);
        try (var in = getClass().getClassLoader().getResourceAsStream(TARGET.replace('.', '/') + ".class")) {
            if (in == null) return false;
            verifyOriginal(in.readAllBytes());
            return true;
        } catch (IOException failure) {
            throw new IllegalStateException("Cannot verify native Crimson Cult target", failure);
        }
    }
    @Override public void onLoad(String mixinPackage) {}
    @Override public String getRefMapperConfig() { return null; }
    @Override public void acceptTargets(Set<String> mine, Set<String> others) {}
    @Override public List<String> getMixins() { return null; }
    @Override public void preApply(String name, ClassNode node, String mixin, IMixinInfo info) {}
    @Override public void postApply(String name, ClassNode node, String mixin, IMixinInfo info) {}
}
