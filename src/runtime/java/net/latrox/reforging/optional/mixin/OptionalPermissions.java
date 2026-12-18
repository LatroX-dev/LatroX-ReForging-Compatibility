package net.latrox.reforging.optional.mixin;

import com.arcadia.lib.permissions.LuckPermsBackend;
import com.arcadia.lib.permissions.PermissionBackend;
import net.latrox.reforging.optional.OptionalSources;
import net.neoforged.fml.ModList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "com.arcadia.lib.permissions.LuckPermsBackend", remap = false)
abstract class OptionalPermissions {
    @Inject(method = "createOrFallback()Lcom/arcadia/lib/permissions/PermissionBackend;",
            at = @At("HEAD"), cancellable = true, remap = false)
    private static void reforging$resolveProvider(CallbackInfoReturnable<PermissionBackend> callback) {
        // Preserve the original late binding and diagnostics for installed providers.
        if (ModList.get().isLoaded("luckperms")
                || OptionalSources.providerPresent(LuckPermsBackend.class.getClassLoader())) return;
        // The original missing-API result. PermissionService chooses the fallback for this server type.
        callback.setReturnValue(null);
    }
}
