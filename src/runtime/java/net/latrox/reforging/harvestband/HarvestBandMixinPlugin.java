package net.latrox.reforging.harvestband;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Set;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

/**
 * Guards ReForging's Harvest Goddess Band compatibility mixin against absent or
 * structurally incompatible Forsaken Relics builds without initializing Minecraft
 * or mod classes during early Mixin discovery.
 */
public final class HarvestBandMixinPlugin implements IMixinConfigPlugin {
    public static final String TARGET = "com.forsakenrelics.HarvestBandItem";
    private static final String TARGET_RESOURCE = "com/forsakenrelics/HarvestBandItem.class";
    private static final String MODE_RESOURCE = "com/forsakenrelics/HarvestBandItem$Mode.class";
    private static final String RELIC_DROPS_RESOURCE = "com/forsakenrelics/RelicDrops.class";
    private static final String RELIC_DROPS_RESULT_RESOURCE = "com/forsakenrelics/RelicDrops$Result.class";
    private static final String CROP_TRAITS_RESOURCE = "com/forsakenrelics/CropTraitsHook.class";
    private static final String RELIC_RESOURCE = "com/forsakenrelics/relic/ForsakenRelic.class";
    private static final String ABILITY_RESOURCE = "com/forsakenrelics/relic/Ability.class";

    public static final String TICK_DESC =
            "(Lnet/minecraft/server/level/ServerPlayer;Lnet/minecraft/world/item/ItemStack;Z)V";
    public static final String GROWTH_DESC =
            "(Lnet/minecraft/server/level/ServerPlayer;Lnet/minecraft/world/item/ItemStack;I)V";
    public static final String ROLL_DESC =
            "(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;"
                    + "Lnet/minecraft/world/level/block/state/BlockState;"
                    + "Lnet/minecraft/world/level/block/entity/BlockEntity;"
                    + "Lnet/minecraft/server/level/ServerPlayer;"
                    + "Lnet/minecraft/world/item/ItemStack;)"
                    + "Lcom/forsakenrelics/RelicDrops$Result;";
    public static final String PLANTED_DESC =
            "(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;"
                    + "Lnet/minecraft/world/level/block/state/BlockState;"
                    + "Lnet/minecraft/world/item/ItemStack;)V";

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        return shouldApply(getClass().getClassLoader(), targetClassName);
    }

    public static boolean shouldApply(ClassLoader cl, String targetClassName) {
        if (!TARGET.equals(targetClassName)) {
            throw new IllegalStateException("Unexpected Harvest Goddess Band mixin target: " + targetClassName);
        }
        byte[] targetBytes = readResource(cl, TARGET_RESOURCE);
        if (targetBytes == null) {
            return false;
        }
        verifyTarget(targetBytes);
        verifySupportingClasses(cl);
        return true;
    }

    public static void verifyTarget(byte[] targetBytes) {
        ClassNode node = parse(targetBytes);
        require("com/forsakenrelics/HarvestBandItem".equals(node.name),
                "unexpected class name " + node.name);
        require(hasStaticField(node, "LAST_TICK", "Ljava/util/Map;"),
                "missing static LAST_TICK Map field");
        require(hasInstanceMethod(node, "tick", TICK_DESC),
                "missing HarvestBandItem.tick" + TICK_DESC);
        require(hasInstanceMethod(node, "growth", GROWTH_DESC),
                "missing HarvestBandItem.growth" + GROWTH_DESC);
    }

    public static void verifySupportingClasses(ClassLoader cl) {
        byte[] modeBytes = requireResource(cl, MODE_RESOURCE);
        ClassNode modeNode = parse(modeBytes);
        require(hasStaticMethod(modeNode, "of", "(Ljava/lang/String;)Lcom/forsakenrelics/HarvestBandItem$Mode;"),
                "missing HarvestBandItem$Mode.of");

        byte[] dropsBytes = requireResource(cl, RELIC_DROPS_RESOURCE);
        ClassNode dropsNode = parse(dropsBytes);
        require(hasStaticMethod(dropsNode, "roll", ROLL_DESC),
                "missing RelicDrops.roll" + ROLL_DESC);

        byte[] resultBytes = requireResource(cl, RELIC_DROPS_RESULT_RESOURCE);
        ClassNode resultNode = parse(resultBytes);
        require(hasInstanceMethod(resultNode, "items", "()Ljava/util/List;"),
                "missing RelicDrops$Result.items");
        require(hasInstanceMethod(resultNode, "experience", "()I"),
                "missing RelicDrops$Result.experience");

        byte[] traitsBytes = requireResource(cl, CROP_TRAITS_RESOURCE);
        ClassNode traitsNode = parse(traitsBytes);
        require(hasStaticMethod(traitsNode, "planted", PLANTED_DESC),
                "missing CropTraitsHook.planted");

        byte[] relicBytes = requireResource(cl, RELIC_RESOURCE);
        ClassNode relicNode = parse(relicBytes);
        require(hasAbstractOrInstanceMethod(
                        relicNode,
                        "ability",
                        "(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/item/ItemStack;"
                                + "Ljava/lang/String;)Lcom/forsakenrelics/relic/Ability;"),
                "missing ForsakenRelic.ability");

        byte[] abilityBytes = requireResource(cl, ABILITY_RESOURCE);
        ClassNode abilityNode = parse(abilityBytes);
        require(hasAbstractOrInstanceMethod(abilityNode, "usable", "()Z"), "missing Ability.usable");
        require(hasAbstractOrInstanceMethod(abilityNode, "stat", "(Ljava/lang/String;)D"), "missing Ability.stat");
        require(hasAbstractOrInstanceMethod(abilityNode, "rank", "(Ljava/lang/String;)Z"), "missing Ability.rank");
        require(hasAbstractOrInstanceMethod(abilityNode, "mode", "()Ljava/lang/String;"), "missing Ability.mode");
        require(hasAbstractOrInstanceMethod(abilityNode, "experience", "(Ljava/lang/String;D)V"),
                "missing Ability.experience");
        require(hasAbstractOrInstanceMethod(abilityNode, "metric", "(Ljava/lang/String;D)V"),
                "missing Ability.metric");
    }

    private static byte[] requireResource(ClassLoader cl, String resource) {
        byte[] bytes = readResource(cl, resource);
        require(bytes != null, "missing required Forsaken Relics class " + resource);
        return bytes;
    }

    private static byte[] readResource(ClassLoader cl, String resource) {
        try (InputStream in = cl.getResourceAsStream(resource)) {
            return in == null ? null : in.readAllBytes();
        } catch (IOException e) {
            throw new IllegalStateException("Cannot inspect Forsaken Relics class " + resource, e);
        }
    }

    private static ClassNode parse(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        return node;
    }

    private static boolean hasStaticField(ClassNode node, String name, String desc) {
        for (FieldNode f : node.fields) {
            if (name.equals(f.name) && desc.equals(f.desc) && (f.access & Opcodes.ACC_STATIC) != 0) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasStaticMethod(ClassNode node, String name, String desc) {
        for (MethodNode m : node.methods) {
            if (name.equals(m.name) && desc.equals(m.desc)
                    && (m.access & Opcodes.ACC_STATIC) != 0
                    && (m.access & (Opcodes.ACC_ABSTRACT | Opcodes.ACC_NATIVE)) == 0) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasInstanceMethod(ClassNode node, String name, String desc) {
        for (MethodNode m : node.methods) {
            if (name.equals(m.name) && desc.equals(m.desc)
                    && (m.access & (Opcodes.ACC_STATIC | Opcodes.ACC_ABSTRACT | Opcodes.ACC_NATIVE)) == 0) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasAbstractOrInstanceMethod(ClassNode node, String name, String desc) {
        for (MethodNode m : node.methods) {
            if (name.equals(m.name) && desc.equals(m.desc) && (m.access & Opcodes.ACC_STATIC) == 0) {
                return true;
            }
        }
        return false;
    }

    private static void require(boolean condition, String detail) {
        if (!condition) {
            throw new IllegalStateException(
                    "ReForging Harvest Goddess Band compatibility requires a compatible Forsaken Relics build: "
                            + detail);
        }
    }

    @Override
    public void onLoad(String mixinPackage) {}

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {}

    @Override
    public List<String> getMixins() {
        return null;
    }

    @Override
    public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {}

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {}
}
