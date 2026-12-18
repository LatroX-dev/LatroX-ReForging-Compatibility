package net.latrox.reforging.reload.client;

import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.objectweb.asm.tree.ClassNode;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

/** Runtime-side only; no Minecraft class references and no early-provider package. */
public final class AlexReloadMixinPlugin implements IMixinConfigPlugin {
    public static final String TARGET = "com.github.alexthe666.alexsmobs.client.render.OctopusColorRegistry";
    public static final String EXPECTED_SHA256 = "0b9bb50af027cedc142742f67c3b83332ed1f2454711435adda47397c5664524";
    public static final String RELOCATED_TARGET = "com.github.alexthe668.alexsmobs.client.render.OctopusColorRegistry";
    private static final Map<String, String> REVIEWED_TARGETS = Map.of(
            TARGET, EXPECTED_SHA256,
            RELOCATED_TARGET, "4527763d77ef45559f2e9406f4b96a40e58bef751ff40458ac08900c4544bcec");

    public static void verifyOriginal(byte[] bytes) {
        verifyOriginal(TARGET, bytes);
    }

    /** 1.3.2 relocates the class to alexthe668; its normalized class is otherwise identical. */
    public static void verifyOriginal(String target, byte[] bytes) {
        String expected = REVIEWED_TARGETS.get(target);
        if (expected == null) throw new IllegalStateException("Unexpected reload-fix target " + target);
        final String actual;
        try {
            actual = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
        if (!expected.equals(actual)) {
            throw new IllegalStateException("ReForging AlexsMobs reload compatibility requires the reviewed "
                    + "OctopusColorRegistry from alexsmobsneoforge-26.1-1.3.1 or 1.3.2. Native class changed (SHA-256 "
                    + actual + "); update/review the Companion fix before updating this mod.");
        }
    }

    @Override public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        if (!REVIEWED_TARGETS.containsKey(targetClassName)) throw new IllegalStateException("Unexpected reload-fix target " + targetClassName);
        try (var in = AlexReloadMixinPlugin.class.getClassLoader()
                .getResourceAsStream(targetClassName.replace('.', '/') + ".class")) {
            // @Pseudo's optional target may be absent in another installation.
            if (in == null) return false;
            verifyOriginal(targetClassName, in.readAllBytes());
            return true;
        } catch (IOException failure) {
            throw new IllegalStateException("Cannot verify native AlexsMobs reload-fix target", failure);
        }
    }
    @Override public void postApply(String name, ClassNode node, String mixin, IMixinInfo info) {
        LoggerFactory.getLogger("ReForgingReloadFix").info(
                "ReForging reload fix active: AlexsMobs OctopusColorRegistry (native-class SHA-256 verified)");
    }
    @Override public void onLoad(String mixinPackage) {}
    @Override public String getRefMapperConfig() { return null; }
    @Override public void acceptTargets(Set<String> mine, Set<String> others) {}
    @Override public List<String> getMixins() { return null; }
    @Override public void preApply(String name, ClassNode node, String mixin, IMixinInfo info) {}
}
