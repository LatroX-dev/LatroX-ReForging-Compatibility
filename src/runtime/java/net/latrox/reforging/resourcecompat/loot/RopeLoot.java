package net.latrox.reforging.resourcecompat.loot;

import static net.latrox.reforging.resourcecompat.loot.AdditionalLootDrops.*;

import com.yanny.ali.plugin.glm.IGlobalLootModifierPlugin.IRegistry;
import java.util.Optional;
import java.util.function.Supplier;
import net.minecraft.core.registries.Registries;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/** Mirror the actual Supplementaries mode, live item tag and stack constructor. */
public final class RopeLoot {
    private static final String PREFIX = "net.mehvahdjukaar.supplementaries.";

    private RopeLoot() {}

    public static void register(IRegistry registry) {
        optional(registry, PREFIX + "platform.ReplaceRopeByConfigModifier",
                "3904b2c600d08dce73e2ae13bb95d661252e949a3f4a2084cf4ef03e67b19cc9", (entries, type) -> {
            var setting = field(load(PREFIX + "configs.CommonConfigs$Functional"), "ROPE_REPLACE_LOOT_TABLES", Supplier.class);
            var tag = field(load(PREFIX + "reg.ModTags"), "ROPES", TagKey.class);
            var item = field(load(PREFIX + "reg.ModRegistry"), "ROPE_ITEM", Supplier.class);
            entries.registerGlobalLootModifier(type, (utils, modifier) -> {
                if (!BlockLootChanges.terms(modifier).isEmpty()) return Optional.empty();
                var mode = (Enum<?>) ((Supplier<?>) read(setting, null)).get();
                var ropes = ((TagKey<?>) read(tag, null)).cast(Registries.ITEM).orElseThrow();
                var output = (Item) ((Supplier<?>) read(item, null)).get();
                return Optional.of(new FixedStackReplacement(utils, replaces(mode.name()),
                        stack -> stack.is(ropes) && !stack.is(output),
                        stack -> new ItemStack(output, stack.getCount()),
                        "Supplementaries replaces other rope drops with this rope and keeps their count."));
            });
        });
    }

    static boolean replaces(String mode) {
        // In the reviewed version REMOVE appends an empty stack, leaving the original visible.
        return switch (mode) {
            case "REPLACE" -> true;
            case "NONE", "REMOVE" -> false;
            default -> throw new IllegalStateException("Unknown rope replacement mode " + mode);
        };
    }
}
