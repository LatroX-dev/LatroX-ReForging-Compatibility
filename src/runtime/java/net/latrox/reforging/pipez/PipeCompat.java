package net.latrox.reforging.pipez;

import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLLoader;

/** Connects Pipez chemical pipes to Mekanism's NeoForge transfer API when exact reviewed builds are loaded. */
@Mod("reforging_pipez_compat")
public final class PipeCompat {
    public PipeCompat(IEventBus bus) {
        if (supported()) {
            ChemicalBridge.register(bus);
        }
    }

    public static boolean supported() {
        final net.neoforged.fml.loading.LoadingModList mods;
        try {
            mods = FMLLoader.getCurrent().getLoadingModList();
        } catch (IllegalStateException unavailable) {
            return false;
        }
        if (mods == null) return false;
        return mods.getMods().stream().anyMatch(m -> m.getModId().equals("pipez")
                && m.getVersion().toString().equals("1.2.31+26.1.2"))
            && mods.getMods().stream().anyMatch(m -> m.getModId().equals("mekanism")
                && m.getVersion().toString().equals("10.8.0")
                && "2.11".equals(m.getOwningFile().getFile().getContents().getManifest()
                    .getMainAttributes().getValue("Version-Locked-Release")));
    }
}
