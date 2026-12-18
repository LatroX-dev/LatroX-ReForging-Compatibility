package net.latrox.reforging.resourcecompat.mixin;

import java.util.Optional;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Resolve superseded legacy face markers through the active pack's filtered resource set. */
@Pseudo
@Mixin(targets = "dev.ftb.mods.ftblibrary.icon.EntityIconLoader", remap = false)
public abstract class EntityIconLoaderMixin {
    @Redirect(method = "prepare(Lnet/minecraft/server/packs/resources/ResourceManager;Lnet/minecraft/util/profiling/ProfilerFiller;)Ljava/util/Map;",
            at = @At(value = "INVOKE", ordinal = 0, target = "Lnet/minecraft/server/packs/resources/ResourceManager;getResource(Lnet/minecraft/resources/Identifier;)Ljava/util/Optional;"),
            require = 0, remap = false)
    private Optional<Resource> reforging$legacyFace(ResourceManager manager, Identifier id) {
        if (!id.getNamespace().equals("ftblibrary")) return manager.getResource(id);
        String path = id.getPath();
        return switch (path) {
            case "textures/faces/alexsmobs/blobfish.invisible",
                 "textures/faces/alexsmobs/bone_serpent_part.invisible",
                 "textures/faces/alexsmobs/centipede_body.invisible",
                 "textures/faces/alexsmobs/centipede_tail.invisible",
                 "textures/faces/alexsmobs/cockroach.invisible",
                 "textures/faces/alexsmobs/crow.invisible",
                 "textures/faces/alexsmobs/fly.invisible",
                 "textures/faces/alexsmobs/hummingbird.invisible",
                 "textures/faces/alexsmobs/leafcutter_ant.invisible",
                 "textures/faces/alexsmobs/lobster.invisible",
                 "textures/faces/artifacts/mimic.invisible" -> {
                // Use the effective pack stack, including user packs above ReForging.
                String parent = path.substring(0, path.lastIndexOf('/'));
                yield Optional.ofNullable(manager.listResources(parent, id::equals).get(id));
            }
            default -> manager.getResource(id);
        };
    }
}
