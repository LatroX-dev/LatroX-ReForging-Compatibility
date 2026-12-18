package net.latrox.reforging.platformlog;

import net.neoforged.fml.common.Mod;
import org.apache.logging.log4j.LogManager;

@Mod("reforging_platform_logs")
public final class PlatformLogBridge {
    public PlatformLogBridge() {
        if (FabricLogBridge.install()) {
            LogManager.getLogger("ReForging/PlatformLogs").info(
                "Completed Fabric loader logging handoff; startup buffer replayed and obsolete shutdown hook removed");
        }
    }
}
