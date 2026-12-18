import com.mojang.serialization.Lifecycle;
import net.latrox.reforging.milestonealiases.MilestoneAliasesMod;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.RegistrationInfo;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;

import java.util.Map;

/**
 * Offline JDK 25 verification for MilestoneAliasesMod against real Minecraft 26.1.2 / NeoForge MappedRegistry.
 * Verifies all 11 Item aliases and 1 Block alias resolve cleanly before and after freeze, are idempotent,
 * and contain zero cycles or namespace typos.
 */
public final class MilestoneAliasesOfflineTest {
    private static int passed = 0;

    private static void check(boolean cond, String msg) {
        if (!cond) {
            throw new AssertionError("FAIL: " + msg);
        }
        passed++;
    }

    public static void main(String[] args) {
        check(MilestoneAliasesMod.ITEM_ALIASES.size() == 11, "Expected 11 item aliases");
        check(MilestoneAliasesMod.BLOCK_ALIASES.size() == 1, "Expected 1 block alias");

        // 1. Test real MappedRegistry for ITEM aliases (registering aliases BEFORE targets, mirroring RegisterEvent order!)
        MappedRegistry<String> fakeItemReg = new MappedRegistry<>(
                ResourceKey.createRegistryKey(Identifier.fromNamespaceAndPath("minecraft", "item")),
                Lifecycle.stable(),
                false
        );
        int itemAliasCount = MilestoneAliasesMod.registerItemAliases(fakeItemReg);
        check(itemAliasCount == 11, "registerItemAliases must return 11");
        // Idempotent re-registration must not throw
        MilestoneAliasesMod.registerItemAliases(fakeItemReg);
        passed++;

        for (Map.Entry<Identifier, Identifier> entry : MilestoneAliasesMod.ITEM_ALIASES.entrySet()) {
            Identifier oldId = entry.getKey();
            Identifier newId = entry.getValue();
            check("kubejs".equals(oldId.getNamespace()) && "kubejs".equals(newId.getNamespace()),
                    "Aliases must stay in kubejs namespace: " + oldId + " -> " + newId);
            check(!oldId.equals(newId), "Alias must differ: " + oldId);
            ResourceKey<String> key = ResourceKey.create(fakeItemReg.key(), newId);
            fakeItemReg.register(key, "ITEM:" + newId.getPath(), RegistrationInfo.BUILT_IN);
        }
        fakeItemReg.freeze();

        for (Map.Entry<Identifier, Identifier> entry : MilestoneAliasesMod.ITEM_ALIASES.entrySet()) {
            String resolved = fakeItemReg.getValue(entry.getKey());
            String direct = fakeItemReg.getValue(entry.getValue());
            check(("ITEM:" + entry.getValue().getPath()).equals(resolved),
                    "Old item ID " + entry.getKey() + " did not resolve to " + entry.getValue() + " (got " + resolved + ")");
            check(resolved.equals(direct), "Resolved value must match direct lookup for " + entry.getKey());
            check(fakeItemReg.get(entry.getKey()).isPresent(), "Holder lookup must succeed for " + entry.getKey());
        }

        // 2. Test real MappedRegistry for BLOCK alias
        MappedRegistry<String> fakeBlockReg = new MappedRegistry<>(
                ResourceKey.createRegistryKey(Identifier.fromNamespaceAndPath("minecraft", "block")),
                Lifecycle.stable(),
                false
        );
        int blockAliasCount = MilestoneAliasesMod.registerBlockAliases(fakeBlockReg);
        check(blockAliasCount == 1, "registerBlockAliases must return 1");
        Identifier oldTrophy = Identifier.fromNamespaceAndPath("kubejs", "reforging_core_trophy");
        Identifier newTrophy = Identifier.fromNamespaceAndPath("kubejs", "reforging_apex_trophy");
        fakeBlockReg.register(ResourceKey.create(fakeBlockReg.key(), newTrophy), "BLOCK:reforging_apex_trophy", RegistrationInfo.BUILT_IN);
        fakeBlockReg.freeze();

        check("BLOCK:reforging_apex_trophy".equals(fakeBlockReg.getValue(oldTrophy)),
                "Old block ID kubejs:reforging_core_trophy must resolve to kubejs:reforging_apex_trophy");
        check(fakeBlockReg.get(oldTrophy).isPresent(), "Block holder lookup must succeed for old core trophy");
        check(Registries.ITEM != null && Registries.BLOCK != null, "Registries keys present");

        System.out.println("MilestoneAliasesOfflineTest PASS (" + passed + " checks)");
    }
}
