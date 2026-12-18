package net.latrox.reforging.materialemi;

import java.io.InputStream;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.LoggerFactory;

/** Checks original recipe providers without initializing their classes. */
public final class NativeRecipeClassGuard {
    static final String VANILLA_PROVIDER = "dev.emi.emi.VanillaPlugin";
    public static final String COOKING = "dev.emi.emi.recipe.EmiCookingRecipe";
    public static final String CRAFTING = "dev.emi.emi.api.recipe.EmiCraftingRecipe";
    public static final String SHAPED = "dev.emi.emi.recipe.EmiShapedRecipe";
    public static final String SHAPELESS = "dev.emi.emi.recipe.EmiShapelessRecipe";
    public static final String RECIPE = "dev.emi.emi.api.recipe.EmiRecipe";
    public static final String JEMI = "dev.emi.emi.jemi.JemiRecipe";
    // Reviewed original class resources from SEMI 1.1.24 and the pack's native machine
    // recipe providers. Changes to unrelated classes do not disable these scoped providers.
    private static final Map<String, String> REVIEWED = Map.ofEntries(
            Map.entry(VANILLA_PROVIDER, "7acfeb4bb31038699516b7f0301db99a9479474b16e9ab89c7b63723364cbb4a"),
            Map.entry(COOKING, "d63ae9a3c52dee8e3d4bcf803c044400e6d81d6a5a05056e32979f0125ac84f1"),
            Map.entry(CRAFTING, "50cccf07ecdd4338ab96adc3bcdf9a87401f8e0dda85cadeba5b687562affb8d"),
            Map.entry(SHAPED, "c375a7505ee031c1b4415bf09c3baab548ec25a1a6de2a94375fcd9016dabeed"),
            Map.entry(SHAPELESS, "53a436e08546f53d947831f43eb2978acbd6b1bb30d320c9bb0ca9fac6979a6c"),
            Map.entry(RECIPE, "85bd2fc4df3ba006c81c3add495ee404832b577d89ea720afc207e762eac218b"),
            Map.entry(JEMI, "352e15820c41f2b251f9da74748ac9c0ffc51e88e12eaa8f2246496660c48d20"),
            Map.entry("me.jddev0.ep.recipe.PulverizerRecipe", "3f337e040390b6f633644c1a71552001aaea70487044a822ffb7f85df57700e0"),
            Map.entry("me.jddev0.ep.recipe.CompressorRecipe", "1aad1500a62de1c800c6b6a913a984366f309b1b9ab53c99b3d1ae7a956a76dd"),
            Map.entry("com.enderio.enderio.content.machines.sag_mill.SagMillingRecipe", "06e54f6ab220f083e16d95b15354e2e87c743399bdbc366e87f1ba65b89e5d58"),
            Map.entry("com.enderio.enderio.content.machines.alloy.AlloySmeltingRecipe", "0d92b3c4fb247c99ea08e4a179774a0837fd2b2b205128cfc66464a309b5f9a3"),
            Map.entry("com.Infinity.Nexus.Mod.recipe.CrusherRecipes", "fbdfe4e620fcc35b0a0e47c04dac87ba00ec451a7c6120686d3e2e5d10d5b57b"),
            Map.entry("com.Infinity.Nexus.Miner.recipes.MinerRecipe", "7becaa93e0ed509dd9d90da80a3df86f80a94c45fc790093b2240deff9976585"),
            Map.entry("rearth.oritech.init.recipes.OritechRecipe", "6f3213e7136b0cdee91d1afa8c288084f19163f7dff25d7b9c3dfea571186dc8"));
    // Nexus 7.1.0 changes only the JSON output decoder in this class to its
    // native component-aware lenient codec; result access and machine behavior
    // used by this provider retain their reviewed contracts.
    // PF-EMI 2.0.0+26.1.2 retains all reviewed recipe fields, constructors and display contracts.
    private static final Map<String, Set<String>> REVIEWED_UPDATES = Map.ofEntries(
            Map.entry("com.Infinity.Nexus.Mod.recipe.CrusherRecipes",
                    Set.of("4a93619fb983079b5f170435382ffb070a6bcaa397fd263191a191bbd4cfcfd2")),
            Map.entry(VANILLA_PROVIDER, Set.of("08b8774959510fcf4e4aba05f3b32300adaca4a1ecce75d877a2aaf162f2ee01")),
            Map.entry(COOKING, Set.of("4990ff3394930630d82b8e4a87c86b0d493b6d63043e06ebaf91a471a9edf3a3")),
            Map.entry(SHAPED, Set.of("8874d6eac889c1a707343ba9a45671cfd40a06810941f827e248a39589a04a5d")),
            Map.entry(SHAPELESS, Set.of("e45324e4e00dc0de67884e8fc2e893c6916424c9c265403fccc19e306a586770")),
            Map.entry(RECIPE, Set.of("b1862edad5704ef4c08b88d3068488f633e80595f59f0c293aad0e1ae05a89a9")),
            Map.entry(JEMI, Set.of("edb6edcf26a3b70ce9017b795ec275ac72a08b3389294f865fd5ad696a23638c")));
    private static final Map<String, Boolean> CHECKED = new ConcurrentHashMap<>();

    private NativeRecipeClassGuard() {}

    public static boolean supports(String className) {
        return CHECKED.computeIfAbsent(className, NativeRecipeClassGuard::check);
    }

    private static boolean check(String className) {
        String expected = REVIEWED.get(className);
        if (expected != null) {
            try (InputStream stream = NativeRecipeClassGuard.class.getClassLoader()
                    .getResourceAsStream(className.replace('.', '/') + ".class")) {
                if (stream != null) {
                    String actual = HexFormat.of().formatHex(
                            MessageDigest.getInstance("SHA-256").digest(stream.readAllBytes()));
                    if (expected.equals(actual)
                            || REVIEWED_UPDATES.getOrDefault(className, Set.of()).contains(actual)) return true;
                }
            } catch (Exception error) {
                // An unavailable or changed provider must leave ordinary recipe views usable.
            }
        }
        LoggerFactory.getLogger("ReForgingMaterialRecipes").warn(
                "Keeping native recipe views for unreviewed or unavailable class {}", className);
        return false;
    }
}
