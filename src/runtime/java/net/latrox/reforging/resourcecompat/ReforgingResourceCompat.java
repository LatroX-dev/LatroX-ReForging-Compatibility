package net.latrox.reforging.resourcecompat;

import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.ModifyDefaultComponentsEvent;

/**
 * Optional ReForging integration bridges that allow ReSource Unified to run cleanly in native
 * mode without separate helper JARs in overrides/mods/.
 */
@Mod("reforging_resource_compat")
public final class ReforgingResourceCompat {
    public ReforgingResourceCompat(IEventBus modBus) {
        modBus.addListener(ReforgingResourceCompat::onModifyDefaultComponents);
        if (ModList.get().isLoaded("ftbic") && ModList.get().isLoaded("resourceunified")) {
            NeoForge.EVENT_BUS.addListener(FtbicRefiningCompat::onPlayerTick);
        }
    }

    private static void onModifyDefaultComponents(ModifyDefaultComponentsEvent event) {
        if (ModList.get().isLoaded("botania") && ModList.get().isLoaded("resourceunified")) {
            ShearRepairs.addLegacyMaterials(event);
        }
        if (ModList.get().isLoaded("ftbic") && ModList.get().isLoaded("resourceunified")) {
            FtbicRefiningCompat.applyDefaults(event);
        }
    }
}
