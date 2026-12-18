package net.latrox.reforging.optional;

import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.neoforged.fml.jarcontents.JarContents;
import net.neoforged.fml.loading.FMLLoader;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

/** Restrict optional source adapters to the reviewed provider and recipe contracts. */
public final class OptionalSourcePlugin implements IMixinConfigPlugin {
    static final Map<String, String> PERMISSIONS = Map.of(
        "com/arcadia/lib/permissions/LuckPermsBackend.class", "e6bfc70f435d1a7fe3faea447b597ddab2e8d03168db39eab030f26e84659df0",
        "com/arcadia/lib/permissions/PermissionBackend.class", "87a3312919b56487e2fd76cf75e247e9a2fe86721793a4f6c62bba84b8ed3dbf",
        "com/arcadia/lib/permissions/PermissionService.class", "bb1ee6e2eaa6dad0144929e817b2965146462775f68248bd4967f5d195e8d081"
    );
    static final Map<String, String> RECIPES = Map.of(
        "cy/jdkdigital/productivebees/client/helper/RecipeHelper.class", "394683bafcbf51e73a5d20d971cc05001185d8c7504b4c034aa9c1b92e87682d",
        "cy/jdkdigital/productivebees/util/BeeCreator.class", "3c40c226757cee9c08829f6b79b5334a7f710a2e7c0e7596dc19d1be3b57580d",
        "cy/jdkdigital/productivebees/common/crafting/ingredient/BeeIngredient.class", "2eb1b0867be3966ac2a84a1997cf7d034686052aa468c2f6a09c1c144d9fb271",
        "cy/jdkdigital/productivebees/setup/BeeRegistries.class", "b86f1e071a6ae0973a2f2025638da739941af9a20a0b8fea79a92dfa3e945066"
    );

    static boolean accepts(JarContents archive, Map<String, String> classes) {
        try {
            var sha = MessageDigest.getInstance("SHA-256");
            for (var entry : classes.entrySet()) {
                String path = entry.getKey();
                if (!archive.containsFile(path)) return false;
                String actual = HexFormat.of().formatHex(sha.digest(archive.readFile(path)));
                if (!entry.getValue().equals(actual)) return false;
            }
            return true;
        } catch (IOException | NoSuchAlgorithmException ignored) {
            return false;
        }
    }

    private static boolean present(String id, Map<String, String> classes) {
        var loader = FMLLoader.getCurrentOrNull();
        var mods = loader == null ? null : loader.getLoadingModList();
        var file = mods == null ? null : mods.getModFileById(id);
        return file != null && accepts(file.getFile().getContents(), classes);
    }

    @Override public boolean shouldApplyMixin(String target, String mixin) {
        return switch (target) {
            case "com.arcadia.lib.permissions.LuckPermsBackend" -> present("arcadia_lib", PERMISSIONS);
            case "cy.jdkdigital.productivebees.client.helper.RecipeHelper" -> present("productivebees", RECIPES);
            default -> false;
        };
    }

    @Override public void onLoad(String packageName) {}
    @Override public String getRefMapperConfig() { return null; }
    @Override public void acceptTargets(Set<String> mine, Set<String> others) {}
    @Override public List<String> getMixins() { return null; }
    @Override public void preApply(String target, ClassNode node, String name, IMixinInfo info) {}
    @Override public void postApply(String target, ClassNode node, String name, IMixinInfo info) {}
}
