package net.latrox.reforging.questlock;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.fml.loading.FMLPaths;

/** A local developer grants one game directory permission to use Ember's quest editor. */
public final class QuestAuthoring {
    private static final boolean ENABLED = matchesLocalGrant();

    private QuestAuthoring() {}

    public static boolean enabled() {
        return ENABLED;
    }

    public static boolean allowsHost(ServerPlayer player) {
        if (!ENABLED || player.connection == null || !player.connection.getConnection().isMemoryConnection()) {
            return false;
        }
        MinecraftServer server = player.level().getServer();
        return server.isSingleplayer() && server.isSingleplayerOwner(player.nameAndId());
    }

    private static boolean matchesLocalGrant() {
        try {
            Path home = Path.of(System.getProperty("user.home")).toRealPath();
            Path marker = home.resolve(".reforging/quest-editor-test-profile");
            if (!Files.isRegularFile(marker, LinkOption.NOFOLLOW_LINKS)
                    || !marker.equals(marker.toRealPath()) || Files.size(marker) > 4096) {
                return false;
            }
            var lines = Files.readAllLines(marker);
            return lines.size() == 1 && FMLPaths.GAMEDIR.get().toRealPath().toString().equals(lines.getFirst());
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }
}
