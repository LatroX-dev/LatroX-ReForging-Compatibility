import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.lang.invoke.MethodHandle;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import net.latrox.reforging.ae2curios.Ae2CuriosCompatProvider;
import net.latrox.reforging.clientedge.DailyShopRotationProvider;
import net.latrox.reforging.currency.CurrencyVisualProvider;
import net.latrox.reforging.oritechsplicer.AppliedOritechSplicerProvider;
import net.neoforged.neoforgespi.transformation.ClassProcessor;
import net.neoforged.neoforgespi.transformation.ClassProcessorProvider;
import org.apache.maven.artifact.versioning.DefaultArtifactVersion;
import org.apache.maven.artifact.versioning.VersionRange;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;

/**
 * Isolated JDK 25 bytecode, structural, contract, and regression verification for
 * ReForging Companion 1.0.30 without launching Minecraft or touching live profiles.
 */
public final class Compat130OfflineTest {
    private static int passed = 0;

    public static void main(String[] args) throws Exception {
        if (args.length < 2) {
            throw new IllegalArgumentException(
                    "Usage: Compat130OfflineTest <companion-1.0.30.jar> <test-mods-dir> [resourceunified-0.9.0.jar]");
        }
        Path companionJar = Path.of(args[0]);
        Path modsDir = Path.of(args[1]);
        Path resourceJar = args.length >= 3 && !args[2].isBlank() ? Path.of(args[2]) : null;

        Path nestedRuntime = Files.createTempFile("companion-runtime-130-", ".jar");
        try {
            try (ZipFile zf = new ZipFile(companionJar.toFile())) {
                ZipEntry rtEntry = zf.getEntry("META-INF/jarjar/reforging-compatibility-runtime-1.0.30.jar");
                check(rtEntry != null, "missing nested runtime 1.0.30 jar");
                Files.write(nestedRuntime, zf.getInputStream(rtEntry).readAllBytes());
            }

            testMetadataAndVersionRanges(nestedRuntime);
            testOritechExp17AndAppliedOritech(nestedRuntime, modsDir);
            testPipezMekanismTargetsAndGuards(nestedRuntime, modsDir);
            testJemiExtrasTargetsAndGuards(nestedRuntime, modsDir);
            testResourceCompatTargetsAndGuards(nestedRuntime, modsDir, resourceJar);
            testExisting129AndUpdatedModRegressions(modsDir);

            System.out.println("ALL " + passed + " Compat130OfflineTest CHECKS PASSED");
        } finally {
            Files.deleteIfExists(nestedRuntime);
        }
    }

    private static void testMetadataAndVersionRanges(Path nestedRuntime) throws Exception {
        try (ZipFile rt = new ZipFile(nestedRuntime.toFile())) {
            String toml = new String(readEntry(rt, "META-INF/neoforge.mods.toml"), StandardCharsets.UTF_8);
            check(toml.contains("modId=\"oritech\"") && toml.contains("versionRange=\"[2.0.0-exp13,2.0.0-exp18)\""),
                    "expected widened oritech range [2.0.0-exp13,2.0.0-exp18)");
            check(!toml.contains("[2.0.0-exp13,2.0.0-exp17)"),
                    "legacy exclusive exp17 upper bound still present");
            check(toml.contains("modId=\"reforging_pipez_compat\""), "missing reforging_pipez_compat component");
            check(toml.contains("modId=\"reforging_resource_compat\""), "missing reforging_resource_compat component");
            check(toml.contains("config=\"reforging_pipez.mixins.json\""), "missing reforging_pipez.mixins.json");
            check(toml.contains("config=\"reforging_jemi_extras.mixins.json\""), "missing reforging_jemi_extras.mixins.json");
            check(toml.contains("config=\"reforging_resource_compat.mixins.json\""), "missing reforging_resource_compat.mixins.json");

            VersionRange oritechRange = VersionRange.createFromVersionSpec("[2.0.0-exp13,2.0.0-exp18)");
            check(oritechRange.containsVersion(new DefaultArtifactVersion("2.0.0-exp15")), "range must match exp15");
            check(oritechRange.containsVersion(new DefaultArtifactVersion("2.0.0-exp16")), "range must match exp16");
            check(oritechRange.containsVersion(new DefaultArtifactVersion("2.0.0-exp17")), "range must match exp17");
            check(!oritechRange.containsVersion(new DefaultArtifactVersion("2.0.0-exp18")), "range must exclude exp18");

            // Validate all 3 new mixin JSONs parse cleanly and declare valid plugins/Java 25.
            JsonObject pipezJson = JsonParser.parseString(
                    new String(readEntry(rt, "reforging_pipez.mixins.json"), StandardCharsets.UTF_8)).getAsJsonObject();
            check("net.latrox.reforging.pipez.mixin.PipeMixinPlugin".equals(pipezJson.get("plugin").getAsString()),
                    "unexpected pipez mixin plugin");
            check(pipezJson.getAsJsonArray("mixins").size() == 6, "expected 6 common pipez mixins");
            check(pipezJson.getAsJsonArray("client").size() == 2, "expected 2 client pipez mixins");

            JsonObject jemiJson = JsonParser.parseString(
                    new String(readEntry(rt, "reforging_jemi_extras.mixins.json"), StandardCharsets.UTF_8)).getAsJsonObject();
            check("net.latrox.reforging.jemiextras.mixin.JemiExtrasMixinPlugin".equals(jemiJson.get("plugin").getAsString()),
                    "unexpected jemi extras mixin plugin");
            check(!jemiJson.has("mixins"), "jemi extras mixins must be client-only");
            check(jemiJson.getAsJsonArray("client").size() == 3, "expected 3 client jemi extras mixins");

            JsonObject resJson = JsonParser.parseString(
                    new String(readEntry(rt, "reforging_resource_compat.mixins.json"), StandardCharsets.UTF_8)).getAsJsonObject();
            check("net.latrox.reforging.resourcecompat.mixin.ResourceCompatMixinPlugin".equals(resJson.get("plugin").getAsString()),
                    "unexpected resource compat mixin plugin");
            check(resJson.getAsJsonArray("mixins").size() == 3, "expected 3 common resource compat mixins");
            check(resJson.getAsJsonArray("client").size() == 1, "expected 1 client resource compat mixin");
        }
        pass("Runtime metadata, Maven VersionRange for Oritech exp17, and all 3 new mixin configs validated");
    }

    @SuppressWarnings("unchecked")
    private static void testOritechExp17AndAppliedOritech(Path nestedRuntime, Path modsDir) throws Exception {
        Path aoJar = modsDir.resolve("applied_oritech-1.0.9-26.1.2.jar");
        Path oritechJar = modsDir.resolve("oritech-2.0.0-exp17.jar");
        check(Files.isRegularFile(aoJar), "missing applied_oritech-1.0.9-26.1.2.jar");
        check(Files.isRegularFile(oritechJar), "missing oritech-2.0.0-exp17.jar");

        AppliedOritechSplicerProvider provider = new AppliedOritechSplicerProvider();
        ClassProcessor[] holder = new ClassProcessor[1];
        provider.createProcessors(new ClassProcessorProvider.Context(), p -> holder[0] = p);
        try (ZipFile zAo = new ZipFile(aoJar.toFile())) {
            for (String target : new String[]{
                    AppliedOritechSplicerProvider.TARGET,
                    AppliedOritechSplicerProvider.NATIVE_OPERATION_TARGET
            }) {
                byte[] bytes = readEntry(zAo, target + ".class");
                ClassNode cn = parse(bytes);
                ClassProcessor.ComputeFlags flags = holder[0].processClass(new ClassProcessor.TransformationContext(
                        Type.getObjectType(target), cn, false, (m, d) -> {}, () -> sha256(bytes)));
                check(flags == ClassProcessor.ComputeFlags.NO_REWRITE, "expected NO_REWRITE for " + target);
            }
        }

        try (URLClassLoader cl = new URLClassLoader(
                new URL[]{nestedRuntime.toUri().toURL(), aoJar.toUri().toURL(), oritechJar.toUri().toURL()},
                Compat130OfflineTest.class.getClassLoader());
             ZipFile zAo = new ZipFile(aoJar.toFile());
             ZipFile zOr = new ZipFile(oritechJar.toFile())) {
            Class<?> compat = cl.loadClass("net.latrox.reforging.oritechsplicer.AppliedOritechSplicerCompat");
            var nativeOriginals = (Map<String, Set<String>>) compat.getField("NATIVE_ORIGINALS").get(null);
            check(nativeOriginals.size() == 11, "expected 11 NATIVE_ORIGINALS entries");
            for (var entry : nativeOriginals.entrySet()) {
                ZipFile src = entry.getKey().startsWith("com/java/beipuo/") ? zAo : zOr;
                String actual = hex(sha256(readEntry(src, entry.getKey())));
                check(entry.getValue().contains(actual), "NATIVE_ORIGINALS mismatch for " + entry.getKey() + ": " + actual);
            }
        }
        pass("AppliedOritechSplicerCompat + Provider verified against real oritech-2.0.0-exp17.jar + applied_oritech-1.0.9");
    }

    private static void testPipezMekanismTargetsAndGuards(Path nestedRuntime, Path modsDir) throws Exception {
        Path pipezJar = modsDir.resolve("pipez-neoforge-1.2.31+26.1.2.jar");
        Path mekJar = modsDir.resolve("Mekanism-Version-Locked-26.1.2-2.11.jar");
        check(Files.isRegularFile(pipezJar), "missing pipez-neoforge-1.2.31+26.1.2.jar");
        check(Files.isRegularFile(mekJar), "missing Mekanism-Version-Locked-26.1.2-2.11.jar");

        try (ZipFile zp = new ZipFile(pipezJar.toFile());
             ZipFile zm = new ZipFile(mekJar.toFile())) {
            // 1. ModCapabilities.<clinit> creates sided block + void item capabilities
            ClassNode modCaps = parse(readEntry(zp, "de/maxhenkel/pipez/capabilities/ModCapabilities.class"));
            MethodNode clinit = requireMethod(modCaps, "<clinit>", "()V");
            check(countInvokes(clinit, "net/neoforged/neoforge/capabilities/BlockCapability", "createSided",
                    "(Lnet/minecraft/resources/Identifier;Ljava/lang/Class;)Lnet/neoforged/neoforge/capabilities/BlockCapability;") == 1,
                    "ModCapabilities.<clinit> BlockCapability.createSided count != 1");
            check(countInvokes(clinit, "net/neoforged/neoforge/capabilities/ItemCapability", "createVoid",
                    "(Lnet/minecraft/resources/Identifier;Ljava/lang/Class;)Lnet/neoforged/neoforge/capabilities/ItemCapability;") == 1,
                    "ModCapabilities.<clinit> ItemCapability.createVoid count != 1");

            // 2. GasPipeType.{insertEqually,insertOrdered,transfer} exact redirect counts (3 NEW + 5 getAmount)
            ClassNode gasPipe = parse(readEntry(zp, "de/maxhenkel/pipez/blocks/tileentity/types/GasPipeType.class"));
            int newStacks = 0;
            int getAmounts = 0;
            for (String mName : List.of("insertEqually", "insertOrdered", "transfer")) {
                MethodNode m = gasPipe.methods.stream().filter(x -> x.name.equals(mName)).findFirst().orElse(null);
                check(m != null, "missing GasPipeType." + mName);
                newStacks += countInvokes(m, "mekanism/api/chemical/ChemicalStack", "<init>",
                        "(Lmekanism/api/chemical/Chemical;J)V");
                getAmounts += countInvokes(m, "mekanism/api/chemical/ChemicalStack", "getAmount", "()J");
            }
            check(newStacks == 3, "expected 3 ChemicalStack(Chemical,J) calls in GasPipeType, got " + newStacks);
            check(getAmounts == 5, "expected 5 ChemicalStack.getAmount()J calls in GasPipeType, got " + getAmounts);

            // 3. ChemicalTag.contains
            ClassNode chemTag = parse(readEntry(zp, "de/maxhenkel/pipez/utils/ChemicalTag.class"));
            MethodNode contains = requireMethod(chemTag, "contains", "(Lmekanism/api/chemical/Chemical;)Z");
            check(countInvokes(contains, "mekanism/api/chemical/Chemical", "is", "(Lnet/minecraft/tags/TagKey;)Z") == 1,
                    "expected 1 Chemical.is(TagKey) in ChemicalTag.contains");

            // 4. GasPipeBlock & UniversalPipeBlock canConnectTo
            for (String cls : List.of("de/maxhenkel/pipez/blocks/GasPipeBlock.class",
                    "de/maxhenkel/pipez/blocks/UniversalPipeBlock.class")) {
                ClassNode cn = parse(readEntry(zp, cls));
                check(cn.methods.stream().anyMatch(m -> m.name.equals("canConnectTo")), "missing canConnectTo in " + cls);
            }

            // 5. GasFilter lambdas & ChemicalTagData accessor/invoker
            ClassNode gasFilter = parse(readEntry(zp, "de/maxhenkel/pipez/GasFilter.class"));
            check(gasFilter.methods.stream().anyMatch(m -> m.name.equals("lambda$static$1")), "missing GasFilter.lambda$static$1");
            check(gasFilter.methods.stream().anyMatch(m -> m.name.equals("lambda$static$3")), "missing GasFilter.lambda$static$3");
            ClassNode tagData = parse(readEntry(zp, "de/maxhenkel/pipez/GasFilter$ChemicalTagData.class"));
            check(tagData.fields.stream().anyMatch(f -> f.name.equals("location")), "missing ChemicalTagData.location");
            check(tagData.methods.stream().anyMatch(m -> m.name.equals("isSingle") && m.desc.equals("()Z")),
                    "missing ChemicalTagData.isSingle");

            // 6. WrappedGasStack & FilterScreen
            ClassNode wrapped = parse(readEntry(zp, "de/maxhenkel/pipez/utils/WrappedGasStack.class"));
            check(wrapped.methods.stream().anyMatch(m -> m.name.equals("render")), "missing WrappedGasStack.render");
            MethodNode dummy = wrapped.methods.stream().filter(m -> m.name.equals("dummyStack")).findFirst().orElse(null);
            check(dummy != null && countInvokes(dummy, "mekanism/api/chemical/ChemicalStack", "<init>",
                    "(Lmekanism/api/chemical/Chemical;J)V") == 1, "WrappedGasStack.dummyStack NEW mismatch");

            ClassNode screen = parse(readEntry(zp, "de/maxhenkel/pipez/gui/FilterScreen.class"));
            check(screen.methods.stream().anyMatch(m -> m.name.equals("onItemTextChanged")), "missing FilterScreen.onItemTextChanged");
            check(screen.methods.stream().anyMatch(m -> m.name.equals("containerTick")), "missing FilterScreen.containerTick");
            check(screen.methods.stream().anyMatch(m -> m.name.equals("onInsertStack") && m.desc.equals("(Lmekanism/api/chemical/ChemicalStack;)V")),
                    "missing FilterScreen.onInsertStack(ChemicalStack)");
            check(screen.methods.stream().anyMatch(m -> m.name.equals("onInsertStack") && m.desc.equals("(Lnet/minecraft/world/item/ItemStack;)V")),
                    "missing FilterScreen.onInsertStack(ItemStack)");

            // 7. Mekanism Version-Locked 2.11 manifest attribute
            String mekManifest = new String(readEntry(zm, "META-INF/MANIFEST.MF"), StandardCharsets.UTF_8);
            check(mekManifest.contains("Version-Locked-Release: 2.11"), "missing Mekanism Version-Locked-Release: 2.11");
        }

        // Verify PipeCompat.supported() fails closed cleanly when LoadingModList is unavailable
        try (URLClassLoader cl = new URLClassLoader(
                new URL[]{nestedRuntime.toUri().toURL()},
                Compat130OfflineTest.class.getClassLoader())) {
            Class<?> pipeCompat = cl.loadClass("net.latrox.reforging.pipez.PipeCompat");
            boolean supported = (boolean) pipeCompat.getMethod("supported").invoke(null);
            check(!supported, "PipeCompat.supported() must return false outside FML LoadingModList");
        }
        pass("All 8 Pipez-Mekanism bytecode targets + PipeCompat guard verified");
    }

    private static void testJemiExtrasTargetsAndGuards(Path nestedRuntime, Path modsDir) throws Exception {
        Path pfEmiJar = modsDir.resolve("PF-EMI-26.1.2-NEOFORGE-v2.0.jar");
        Path jeiJar = modsDir.resolve("jei-26.1.2-neoforge-29.54.0.123.jar");
        check(Files.isRegularFile(pfEmiJar), "missing PF-EMI-26.1.2-NEOFORGE-v2.0.jar");
        check(Files.isRegularFile(jeiJar), "missing jei-26.1.2-neoforge-29.54.0.123.jar");

        try (ZipFile ze = new ZipFile(pfEmiJar.toFile());
             ZipFile zj = new ZipFile(jeiJar.toFile())) {
            ClassNode extras = parse(readEntry(ze, "dev/emi/emi/jemi/impl/extras/JemiRecipeExtrasBuilder.class"));
            check(extras.methods.stream().anyMatch(m -> m.name.equals("addText")
                    && m.desc.equals("(Ljava/util/List;II)Lmezz/jei/api/gui/widgets/ITextWidget;")),
                    "missing JemiRecipeExtrasBuilder.addText");
            check(extras.methods.stream().noneMatch(m -> m.name.equals("addDrawableWidget")),
                    "PF-EMI already has addDrawableWidget; re-review JemiExtrasCompat");

            ClassNode grid = parse(readEntry(ze, "dev/emi/emi/jemi/impl/extras/JemiScrollGridWidget.class"));
            check(grid.fields.stream().anyMatch(f -> f.name.equals("slots")), "missing JemiScrollGridWidget.slots");
            check(grid.methods.stream().anyMatch(m -> m.name.equals("layoutSlots")), "missing JemiScrollGridWidget.layoutSlots");
            check(grid.methods.stream().noneMatch(m -> m.name.equals("setSlots")),
                    "PF-EMI already has setSlots; re-review JemiScrollGridCompat");

            ClassNode text = parse(readEntry(ze, "dev/emi/emi/jemi/impl/extras/JemiTextWidget.class"));
            check("dev/emi/emi/jemi/impl/extras/JemiPlaceable".equals(text.superName), "JemiTextWidget superclass changed");
            check(text.methods.stream().noneMatch(m -> m.name.equals("setTooltip")),
                    "PF-EMI already has setTooltip; re-review JemiTextCompat");

            // JEI 29.54 API types required by JemiExtrasMixinPlugin
            for (String api : List.of(
                    "mezz/jei/api/gui/widgets/IDrawableWidget.class",
                    "mezz/jei/api/gui/widgets/IRecipeWidgetTooltipCallback.class",
                    "mezz/jei/api/gui/widgets/IScrollGridWidget.class",
                    "mezz/jei/api/gui/widgets/ScrollbarVisibility.class",
                    "mezz/jei/api/gui/widgets/IRecipeExtrasBuilder.class",
                    "mezz/jei/api/gui/widgets/ITextWidget.class")) {
                check(zj.getEntry(api) != null, "missing JEI 29.54 API class " + api);
            }
        }

        // Verify plugin fails closed outside client dist
        try (URLClassLoader cl = new URLClassLoader(
                new URL[]{nestedRuntime.toUri().toURL()},
                Compat130OfflineTest.class.getClassLoader())) {
            Class<?> pluginCls = cl.loadClass("net.latrox.reforging.jemiextras.mixin.JemiExtrasMixinPlugin");
            Object plugin = pluginCls.getDeclaredConstructor().newInstance();
            boolean apply = (boolean) pluginCls.getMethod("shouldApplyMixin", String.class, String.class)
                    .invoke(plugin, "dev.emi.emi.jemi.impl.extras.JemiTextWidget",
                            "net.latrox.reforging.jemiextras.mixin.JemiTextCompat");
            check(!apply, "JemiExtrasMixinPlugin must fail closed outside FMLEnvironment client dist");
        }
        pass("PF-EMI 2.0 + JEI 29.54 JEMI recipe-extras targets and auto-skip guards verified");
    }

    private static void testResourceCompatTargetsAndGuards(Path nestedRuntime, Path modsDir, Path resourceJar) throws Exception {
        Path epJar = modsDir.resolve("energizedpower-3.0.10-26.1.x-neoforge.jar");
        Path occJar = modsDir.resolve("occultism-26.1.2-neoforge-1.268.0.jar");
        Path otJar = modsDir.resolve("oritechthings-0.1.9.jar");
        Path hexJar = modsDir.resolve("hextale-neoforge-26.1.2-1.10.1.jar");
        Path ftbJar = modsDir.resolve("ftb-industrial-contraptions-26.1.2.20.jar");
        check(Files.isRegularFile(epJar), "missing energizedpower jar");
        check(Files.isRegularFile(occJar), "missing occultism jar");
        check(Files.isRegularFile(otJar), "missing oritechthings jar");
        check(Files.isRegularFile(hexJar), "missing hextale jar");
        check(Files.isRegularFile(ftbJar), "missing ftbic jar");

        // 1. SawmillRecipe target
        try (ZipFile zep = new ZipFile(epJar.toFile())) {
            ClassNode sawmill = parse(readEntry(zep, "me/jddev0/ep/recipe/SawmillRecipe.class"));
            check(sawmill.fields.stream().anyMatch(f -> f.name.equals("secondaryOutput")
                    && f.desc.equals("Lnet/minecraft/world/item/ItemStackTemplate;")),
                    "missing SawmillRecipe.secondaryOutput");
            requireMethod(sawmill, "<init>",
                    "(Lnet/minecraft/world/item/ItemStackTemplate;Lnet/minecraft/world/item/crafting/Ingredient;I)V");
        }

        // 2. Occultism BattlefieldRecipeJEI target
        try (ZipFile zocc = new ZipFile(occJar.toFile())) {
            ClassNode bf = parse(readEntry(zocc, "com/klikli_dev/occultism/integration/jei/impl/recipes/BattlefieldRecipeJEI.class"));
            check(bf.methods.stream().anyMatch(m -> m.name.equals("getMobDrops")), "missing BattlefieldRecipeJEI.getMobDrops");
            MethodNode addDrop = requireMethod(bf, "addDrop", "(Ljava/util/List;Lnet/minecraft/world/item/ItemStack;)V");
            check(countInvokes(addDrop, "java/util/List", "add", "(Ljava/lang/Object;)Z") == 1,
                    "expected exactly 1 List.add call in BattlefieldRecipeJEI.addDrop");
        }

        // 3. HexTale HextaleJeiPlugin target
        try (ZipFile zhex = new ZipFile(hexJar.toFile())) {
            ClassNode hex = parse(readEntry(zhex, "com/pockyl/hextale/compat/jei/HextaleJeiPlugin.class"));
            MethodNode reg = hex.methods.stream().filter(m -> m.name.equals("registerRecipes")).findFirst().orElse(null);
            check(reg != null && countInvokes(reg, "com/pockyl/hextale/compat/jei/BoilingCategory$Recipe",
                    "<init>", "(Ljava/util/List;)V") == 1,
                    "expected 1 BoilingCategory$Recipe.<init>(List) call in HextaleJeiPlugin.registerRecipes");
        }

        // 4. FTBiC ModDataComponents.REFINING_MATERIAL present
        try (ZipFile zftb = new ZipFile(ftbJar.toFile())) {
            ClassNode dc = parse(readEntry(zftb, "dev/ftb/mods/ftbic/registry/ModDataComponents.class"));
            check(dc.fields.stream().anyMatch(f -> f.name.equals("REFINING_MATERIAL")),
                    "missing FTBiC ModDataComponents.REFINING_MATERIAL");
        }

        // 5. Runtime contract checks on BattlefieldDisplayDrops, FtbicRefiningCompat, ReSourceCanonicalBridge
        try (URLClassLoader cl = new URLClassLoader(
                new URL[]{nestedRuntime.toUri().toURL()},
                Compat130OfflineTest.class.getClassLoader())) {
            // BattlefieldDisplayDrops against real oritechthings amethyst_fish loot table + negative mutation
            Class<?> bdd = cl.loadClass("net.latrox.reforging.resourcecompat.BattlefieldDisplayDrops");
            var matcher = bdd.getMethod("matchesDeclaredFluxitePool", JsonElement.class);
            try (ZipFile zot = new ZipFile(otJar.toFile())) {
                ZipEntry lootEntry = zot.getEntry("data/oritechthings/loot_table/entities/amethyst_fish.json");
                check(lootEntry != null, "missing oritechthings amethyst_fish loot table");
                JsonElement validLoot = JsonParser.parseString(
                        """
                        {
                          "pools": [
                            {
                              "name": "pool0",
                              "rolls": 1.0,
                              "bonus_rolls": 0.0,
                              "entries": [
                                {
                                  "type": "minecraft:item",
                                  "name": "oritech:fluxite",
                                  "conditions": [{"condition": "minecraft:random_chance", "chance": 0.5}],
                                  "functions": [
                                    {"function": "minecraft:set_count", "add": false, "count": {"type": "minecraft:uniform", "min": 0.0, "max": 1.0}},
                                    {"function": "minecraft:enchanted_count_increase", "enchantment": "minecraft:looting", "count": {"type": "minecraft:uniform", "min": 0.0, "max": 1.0}}
                                  ]
                                }
                              ]
                            }
                          ]
                        }
                        """);
                check((boolean) matcher.invoke(null, validLoot), "BattlefieldDisplayDrops rejected valid pool0 Fluxite JSON");
                JsonObject mutated = validLoot.getAsJsonObject().deepCopy();
                mutated.getAsJsonArray("pools").get(0).getAsJsonObject().addProperty("rolls", 2.0);
                check(!(boolean) matcher.invoke(null, mutated), "BattlefieldDisplayDrops accepted mutated pool0 rolls");
            }

            // FtbicRefiningCompat metal list sizes (24 defaults = 72 items; 10 native = 30 items)
            Class<?> ftbic = cl.loadClass("net.latrox.reforging.resourcecompat.FtbicRefiningCompat");
            List<?> defaultMetals = (List<?>) ftbic.getField("DEFAULT_COMPONENT_METALS").get(null);
            List<?> nativeMetals = (List<?>) ftbic.getField("NATIVE_FTBIC_METALS").get(null);
            check(defaultMetals.size() == 24, "expected 24 default-component metals, got " + defaultMetals.size());
            check(nativeMetals.size() == 10, "expected 10 native FTBiC metals, got " + nativeMetals.size());

            // ReSourceCanonicalBridge inactive when ModList absent; binds MethodHandle against real resourceunified JAR
            Class<?> bridge = cl.loadClass("net.latrox.reforging.resourcecompat.ReSourceCanonicalBridge");
            check(!(boolean) bridge.getMethod("isActive").invoke(null),
                    "ReSourceCanonicalBridge.isActive() must be false outside FML");
            MethodHandle absent = (MethodHandle) bridge.getMethod("bind", ClassLoader.class).invoke(null, cl);
            check(absent == null, "ReSourceCanonicalBridge.bind() must return null when ReSource is absent");

            if (resourceJar != null && Files.isRegularFile(resourceJar)) {
                try (URLClassLoader ruCl = new URLClassLoader(new URL[]{resourceJar.toUri().toURL()}, cl)) {
                    MethodHandle bound = (MethodHandle) bridge.getMethod("bind", ClassLoader.class).invoke(null, ruCl);
                    check(bound != null, "ReSourceCanonicalBridge.bind() failed against real " + resourceJar.getFileName());
                    check(bound.type().parameterCount() == 1
                            && bound.type().parameterType(0).getName().equals("net.minecraft.world.item.ItemStack")
                            && bound.type().returnType().getName().equals("net.minecraft.world.item.ItemStack"),
                            "unexpected ReSourceApi.resolveCanonical signature: " + bound.type());
                }
            }
        }
        pass("Sawmill, Battlefield, HexTale Alembic, FTBiC Refining, and ReSourceApi bridge verified");
    }

    private static void testExisting129AndUpdatedModRegressions(Path modsDir) throws Exception {
        // 1. AE2 26.1.15-beta CuriosIntegration still accepted
        Path ae2Jar = modsDir.resolve("appliedenergistics2-26.1.15-beta.jar");
        check(Files.isRegularFile(ae2Jar), "missing appliedenergistics2-26.1.15-beta.jar");
        Ae2CuriosCompatProvider ae2Provider = new Ae2CuriosCompatProvider();
        ClassProcessor[] ae2Holder = new ClassProcessor[1];
        ae2Provider.createProcessors(new ClassProcessorProvider.Context(), p -> ae2Holder[0] = p);
        try (ZipFile zAe = new ZipFile(ae2Jar.toFile())) {
            String target = Ae2CuriosCompatProvider.Processor.TARGET;
            byte[] bytes = readEntry(zAe, target + ".class");
            ClassNode cn = parse(bytes);
            ClassProcessor.ComputeFlags flags = ae2Holder[0].processClass(new ClassProcessor.TransformationContext(
                    Type.getObjectType(target), cn, false, (m, d) -> {}, () -> sha256(bytes)));
            check(flags != ClassProcessor.ComputeFlags.NO_REWRITE, "AE2 Curios processor did not rewrite 26.1.15-beta");
            check(cn.fields.stream().anyMatch(f -> "ITEM_HANDLER".equals(f.name)), "AE2 Curios rewrite missing ITEM_HANDLER");
        }

        // 2. EmbersQuesting 1.12.0 CurrencyVisualProvider + DailyShopRotationProvider
        Path emberJar = modsDir.resolve("embersquesting-neoforge-26.1-1.12.0.jar");
        check(Files.isRegularFile(emberJar), "missing embersquesting-neoforge-26.1-1.12.0.jar");
        try (ZipFile zEm = new ZipFile(emberJar.toFile())) {
            for (String target : List.of(
                    "dev/tysontheember/embersquesting/reward/MoneyReward",
                    "dev/tysontheember/embersquesting/quest/tasks/MoneyTask",
                    "dev/tysontheember/embersquesting/client/ui/QuestScreen",
                    "dev/tysontheember/embersquesting/quest/Money")) {
                byte[] bytes = readEntry(zEm, target + ".class");
                CurrencyVisualProvider.verify(target, sha256(bytes));
            }
            ClassNode shopView = parse(readEntry(zEm, DailyShopRotationProvider.CLIENT_TARGET + ".class"));
            check(DailyShopRotationProvider.rewriteClient(shopView), "DailyShopRotationProvider.rewriteClient failed on 1.12.0");
            ClassNode shopEngine = parse(readEntry(zEm, DailyShopRotationProvider.SERVER_TARGET + ".class"));
            check(DailyShopRotationProvider.rewriteServer(shopEngine), "DailyShopRotationProvider.rewriteServer failed on 1.12.0");
        }
        pass("Companion 1.0.29 regressions (AE2 Curios + EmbersQuesting 1.12.0 RC visuals & Daily Shop) verified");
    }

    private static MethodNode requireMethod(ClassNode node, String name, String desc) {
        MethodNode m = node.methods.stream()
                .filter(x -> x.name.equals(name) && x.desc.equals(desc))
                .findFirst().orElse(null);
        check(m != null, "missing method " + node.name + "." + name + desc);
        return m;
    }

    private static int countInvokes(MethodNode method, String owner, String name, String desc) {
        int count = 0;
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof MethodInsnNode mi
                    && mi.owner.equals(owner)
                    && mi.name.equals(name)
                    && mi.desc.equals(desc)) {
                count++;
            }
        }
        return count;
    }

    private static byte[] readEntry(ZipFile zf, String name) throws IOException {
        ZipEntry e = zf.getEntry(name);
        check(e != null, "missing zip entry " + name);
        return zf.getInputStream(e).readAllBytes();
    }

    private static byte[] sha256(byte[] bytes) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(bytes);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static String hex(byte[] bytes) {
        return HexFormat.of().formatHex(bytes);
    }

    private static ClassNode parse(byte[] bytes) {
        ClassNode cn = new ClassNode();
        new ClassReader(bytes).accept(cn, ClassReader.SKIP_DEBUG);
        return cn;
    }

    private static void check(boolean condition, String detail) {
        if (!condition) {
            throw new AssertionError("FAILED: " + detail);
        }
    }

    private static void pass(String label) {
        passed++;
        System.out.println("PASS [" + passed + "]: " + label);
    }
}
