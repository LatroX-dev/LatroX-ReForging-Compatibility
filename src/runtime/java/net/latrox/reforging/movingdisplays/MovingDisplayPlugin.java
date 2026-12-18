package net.latrox.reforging.movingdisplays;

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

/** Match the reviewed display construction and the JEI query only. */
public final class MovingDisplayPlugin implements IMixinConfigPlugin {
    private static final Map<String, String> SOPHISTICATEDCORE = Map.ofEntries(
        Map.entry("net/p3pp3rf1y/sophisticatedcore/compat/recipeviewers/jei/CraftingDisplayCatalogRecipeManagerPluginCompat.class", "6efa38c6eb211f4e38b02d698e317e75c561cc04fbc6862ce3ba965c177e126c"),
        Map.entry("net/p3pp3rf1y/sophisticatedcore/compat/recipeviewers/common/CraftingDisplayView.class", "46fa0dc689b89d6e47442bd50834955ddfc533186f5da19ef31e39ff24b00391"),
        Map.entry("net/p3pp3rf1y/sophisticatedcore/compat/recipeviewers/common/CraftingDisplayVariant.class", "d67979c78696e976e9b036fb886489d44535282b299952b52ceb1fc21ee205d9"),
        Map.entry("net/p3pp3rf1y/sophisticatedcore/compat/recipeviewers/common/CraftingDisplaySpec.class", "347e50c500d735cc9e485ea61cbcb67573da81c321d3391fbf0e061c2290cde6"),
        Map.entry("net/p3pp3rf1y/sophisticatedcore/compat/recipeviewers/common/CraftingDisplaySpec$SpecShapedRecipe.class", "e82c3143b9c0c635c0d5197c36aee87d0eb3d1964e3f5de24e3678ccc30825c8"),
        Map.entry("net/p3pp3rf1y/sophisticatedcore/compat/recipeviewers/common/CraftingDisplaySpec$SpecShapelessRecipe.class", "b1ef1e8f9d2ae35ff1ef5ea30a7e78abe9d0776448f589495700bd85c5317443"),
        Map.entry("net/p3pp3rf1y/sophisticatedcore/compat/recipeviewers/common/IRecipeViewerCraftingSpecRecipe.class", "30418fce34f991ce73701a2aab7bfcdd410eb8de16dc25433c51760badfe9bac"),
        Map.entry("net/p3pp3rf1y/sophisticatedcore/compat/recipeviewers/common/RecipeViewerDisplayCatalog.class", "05f0cc33804cc1bfdd7385291b0f1723ff4e9b19be4cbbe003d1df12d3c814b9"),
        Map.entry("net/p3pp3rf1y/sophisticatedcore/compat/recipeviewers/common/subtypes/PropertyBasedSubtypeInterpreter.class", "57de783a8e0fbd0102e21d3c7600ccf4b98457804b0469d0c30c4329f7f98bf8"),
        Map.entry("net/p3pp3rf1y/sophisticatedcore/compat/recipeviewers/common/ClientRecipeHelper.class", "fb4cc3412748cd85538bc761ebf752044a1038c92f3aa086c60a0f8d039a7046"),
        Map.entry("net/p3pp3rf1y/sophisticatedcore/compat/recipeviewers/common/ClientRecipeHelper$EmptyDisplayIngredient.class", "d2ff551dec8cc1fabee4b7c22a42e4711b3c661e815bde83ffda4bde2572e970"),
        Map.entry("net/p3pp3rf1y/sophisticatedcore/util/SimpleItemContent.class", "7fb7f8db253b07f59a66f12c87a4ff30b747a50d4293a66cde828aa4efcb149e"),
        Map.entry("net/p3pp3rf1y/sophisticatedcore/compat/recipeviewers/common/CorrelatedCraftingFocusBehavior.class", "d144bb0df251ac6c84f514eba9aa61502cd20b4212e2b970b9b18ab263afb94e"),
        Map.entry("net/p3pp3rf1y/sophisticatedcore/compat/recipeviewers/common/SourceResultFocusBehavior.class", "e6361aa57d398ce315e9e689c4a9f45ef0aa6e01c8dd06a88ce96a12b0d5f89e"),
        Map.entry("net/p3pp3rf1y/sophisticatedcore/compat/recipeviewers/common/IFocusBehavior.class", "9ff417429ba48caca949943be52d461ed435b9b53b10d1e24a3eb2ebcbb8c4f3")
    );
    private static final Map<String, String> SOPHISTICATEDSTORAGEINMOTION = Map.ofEntries(
        Map.entry("net/p3pp3rf1y/sophisticatedstorageinmotion/compat/recipeviewers/jei/StorageInMotionJeiPlugin.class", "1dafc85ce1761035cca31c8286b0b8a801f01a23597f419e4e01604577857ae7"),
        Map.entry("net/p3pp3rf1y/sophisticatedstorageinmotion/compat/recipeviewers/common/MovingStorageRecipeViewerDisplays.class", "435e008ee040f647a13b96adcc5fc923e153b3938392e8e830f029e4c206dbeb"),
        Map.entry("net/p3pp3rf1y/sophisticatedstorageinmotion/compat/recipeviewers/common/MovingStorageTierUpgradeRecipesMaker.class", "fc25ff7441190892f94aca1d81d9fbd55b0415251604b278ebb59e5a33f98e46"),
        Map.entry("net/p3pp3rf1y/sophisticatedstorageinmotion/crafting/MovingStorageIngredient.class", "626d0b6bd41d0396d82de836e8e4f23881c905736b85a039f62e822a0735461b"),
        Map.entry("net/p3pp3rf1y/sophisticatedstorageinmotion/item/MovingStorageItem.class", "a6c007eaec3654abf65d4fd984c186219032ee9bc12cde5051cdd66da3177ff4")
    );
    private static final Map<String, String> JEI = Map.ofEntries(
        Map.entry("mezz/jei/api/recipe/advanced/IRecipeManagerPlugin.class", "c534d85b567c84ee92de24586854f93b062fb161639d77757363482e099f2e9d"),
        Map.entry("mezz/jei/api/IModPlugin.class", "6ac997fd08222c9160cd4be1b94efa2c6ba6630043b88f82261fd1786e9ebbb5"),
        Map.entry("mezz/jei/api/registration/IAdvancedRegistration.class", "b433ee16e32fd99ba5e473aa771be0a55c8c8a9c45971a2baf86e50fb4762b7d"),
        Map.entry("mezz/jei/api/registration/IRecipeRegistration.class", "01e251c2a37f9b4e804e7afc0298b2220a2100d47a58f2811c703bf6fd9607f0")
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
        return present("sophisticatedcore", SOPHISTICATEDCORE) &&
                present("sophisticatedstorageinmotion", SOPHISTICATEDSTORAGEINMOTION) &&
                present("jei", JEI);
    }

    @Override public void onLoad(String packageName) {}
    @Override public String getRefMapperConfig() { return null; }
    @Override public void acceptTargets(Set<String> mine, Set<String> others) {}
    @Override public List<String> getMixins() { return null; }
    @Override public void preApply(String target, ClassNode node, String name, IMixinInfo info) {}
    @Override public void postApply(String target, ClassNode node, String name, IMixinInfo info) {}
}
