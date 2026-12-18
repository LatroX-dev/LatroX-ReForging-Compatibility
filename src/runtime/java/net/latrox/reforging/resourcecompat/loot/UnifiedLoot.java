package net.latrox.reforging.resourcecompat.loot;

import static net.latrox.reforging.resourcecompat.loot.AdditionalLootDrops.*;
import static net.latrox.reforging.resourcecompat.loot.ContextualEntries.matches;

import com.yanny.ali.plugin.glm.IGlobalLootModifierPlugin.IRegistry;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/** Query the current ReSource selection without calling the gameplay hook or incrementing its counters. */
public final class UnifiedLoot {
    private static final String PREFIX = "dev.latrox.resourceunified.pack.";

    private UnifiedLoot() {}

    public static void register(IRegistry registry) {
        if (!matches(PREFIX + "PackGameplayHooks",
                "f8aaffc79af3dfc3c1e614a7428f045bf52fb23d73a20eae09b2584b24c0a33d")
                || !matches(PREFIX + "ComponentGuard",
                "a42152f9b53f006a2e3a131c8024649bf11d371bf42593623104cf1b50eeff86")) return;
        optional(registry, PREFIX + "MaterialSelectionLootModifier",
                "0de7cf64d78412dbf5ff3b070b2d0a63a27951a6f1c3b786049fa579477eee2f", (entries, type) -> {
            var current = load(PREFIX + "PackGameplayHooks").getMethod("currentResolution");
            var loot = current.getReturnType().getMethod("lootReplacements");
            var target = load(PREFIX + "SelectionResolver$ReplacementTarget");
            var id = target.getMethod("targetId");
            var components = target.getMethod("allowedStackComponents");
            var ignored = target.getMethod("ignoredPrototypeComponents");
            var guard = load(PREFIX + "ComponentGuard");
            var check = guard.getMethod("checkStackCompatibility", ItemStack.class, Item.class, Set.class, Set.class);
            var allowed = check.getReturnType().getMethod("allowed");
            var convert = guard.getMethod("convertStack", ItemStack.class, Item.class);
            entries.registerGlobalLootModifier(type, (utils, modifier) -> {
                if (!BlockLootChanges.terms(modifier).isEmpty()) return Optional.empty();
                var selected = (Map<?, ?>) invoke(loot, invoke(current, null));
                var items = BuiltInRegistries.ITEM;
                return Optional.of(new FixedStackReplacement(utils, !selected.isEmpty(),
                        stack -> !stack.isEmpty() && selected.containsKey(items.getKey(stack.getItem())),
                        stack -> {
                            var source = items.getKey(stack.getItem());
                            var selection = selected.get(source);
                            var destination = (Identifier) invoke(id, selection);
                            if (source.equals(destination)) return stack;
                            var result = items.get(destination).orElse(null);
                            if (result == null) return stack;
                            var valid = invoke(check, null, stack, result.value(),
                                    invoke(components, selection), invoke(ignored, selection));
                            if (!Boolean.TRUE.equals(invoke(allowed, valid))) return stack;
                            return (ItemStack) invoke(convert, null, stack, result.value());
                        }, "ReSource uses the selected material for compatible stacks. Protected components keep the original item."));
            });
        });
    }
}
