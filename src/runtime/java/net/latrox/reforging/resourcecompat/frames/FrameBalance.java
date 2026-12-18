package net.latrox.reforging.resourcecompat.frames;

import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.server.packs.repository.PackSource;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.jarcontents.JarContents;
import net.neoforged.neoforge.event.AddPackFindersEvent;

/** Match two framing saw outputs to their respective shaped crafting costs. */
@EventBusSubscriber(modid = "reforging_resource_compat")
public final class FrameBalance {
    private static final Map<String, String> ORIGINAL = Map.of(
            "framing_saw/framed_pyramid", "e18f77820a5e6ff65e86ae5cecaec2d92ffefdefe03bfa299b39c9388d5a0296",
            "framing_saw/framed_ext_inner_double_corner_slope_panel", "5dc44eb2c5cd0a8e15183713ded5d7fbbef1e6ac59ebd4a180fbcd119497501f",
            "framed_pyramid", "5141ee47128e23a4d70a8a3673d180b46f96f22b7eddecff1a53f93015f2ed87",
            "framed_ext_inner_double_corner_slope_panel", "f5f244736fb9cda899397986e69fcd0afb68234ae10c89ba9316973fd6af8f19"
    );

    private FrameBalance() {}

    static boolean accepts(JarContents archive) {
        try {
            var sha = MessageDigest.getInstance("SHA-256");
            for (var entry : ORIGINAL.entrySet()) {
                String path = "data/framedblocks/recipe/" + entry.getKey() + ".json";
                if (!archive.containsFile(path)) return false;
                String actual = HexFormat.of().formatHex(sha.digest(archive.readFile(path)));
                if (!entry.getValue().equals(actual)) return false;
            }
            return true;
        } catch (IOException | NoSuchAlgorithmException ignored) {
            return false;
        }
    }

    @SubscribeEvent
    public static void register(AddPackFindersEvent event) {
        if (event.getPackType() != PackType.SERVER_DATA) return;
        var source = ModList.get().getModFileById("framedblocks");
        if (source == null || !accepts(source.getFile().getContents())) return;
        event.addPackFinders(Identifier.fromNamespaceAndPath("reforging_resource_compat", "packs/framing_saw"),
                PackType.SERVER_DATA, Component.literal("ReForging Framing Saw Material Balance"),
                PackSource.BUILT_IN, true, Pack.Position.TOP);
    }
}
