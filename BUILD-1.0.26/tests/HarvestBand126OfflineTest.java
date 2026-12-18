import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import net.latrox.reforging.harvestband.HarvestBandMixinPlugin;
import net.latrox.reforging.harvestband.PlantClassifier;
import net.latrox.reforging.harvestband.PlantClassifier.BandMode;
import net.latrox.reforging.harvestband.PlantClassifier.PlantKind;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodNode;

/**
 * Offline JDK 25 structural, classification, and cross-mod bytecode contract verification
 * for ReForging Companion 1.0.26 (reforging_harvest_band). No live game launch required.
 */
public final class HarvestBand126OfflineTest {
    private static int passed = 0;

    public static void main(String[] args) throws Exception {
        if (args.length < 2) {
            throw new IllegalArgumentException(
                    "Usage: HarvestBand126OfflineTest <companion-1.0.26.jar> <test-mods-dir>");
        }
        Path companionJar = Path.of(args[0]);
        Path modsDir = Path.of(args[1]);

        testBandModes();
        testExactClassifications();
        testRealSubclassHierarchies(modsDir);
        testModeAndGrowthFiltering();
        testMixinConfigAndBytecode(companionJar);
        testForsakenRelicsStructuralGuard(modsDir);
        testCrossModBytecodeContracts(modsDir);

        System.out.println("ALL " + passed + " HarvestBand126OfflineTest CHECKS PASSED");
    }

    private static void testBandModes() {
        check(BandMode.of("crops") == BandMode.CROPS, "mode crops");
        check(BandMode.of("EVERYTHING") == BandMode.EVERYTHING, "mode everything");
        check(BandMode.of("Gather") == BandMode.GATHER, "mode gather");
        check(BandMode.of(null) == BandMode.CROPS, "mode null defaults to crops");
        check(BandMode.of("unknown_future_mode") == BandMode.CROPS, "mode unknown defaults to crops");
        pass("BandMode parsing");
    }

    private static void testExactClassifications() {
        // Productive Farming (subclass priority verified against exact class names)
        check(PlantClassifier.classifyExactClassName(
                "cy.jdkdigital.productivefarming.common.block.ProductiveCropBlock") == PlantKind.PF_FIELD_CROP,
                "PF field crop");
        check(PlantClassifier.classifyExactClassName(
                "cy.jdkdigital.productivefarming.common.block.DoubleCropBlock") == PlantKind.PF_DOUBLE_CROP,
                "PF double crop");
        check(PlantClassifier.classifyExactClassName(
                "cy.jdkdigital.productivefarming.common.block.BerryBushBlock") == PlantKind.PF_EVERYTHING,
                "PF berry bush");
        check(PlantClassifier.classifyExactClassName(
                "cy.jdkdigital.productivefarming.common.block.FencedPlantLeafBlock") == PlantKind.PF_EVERYTHING,
                "PF trellis/vine leaf");
        check(PlantClassifier.classifyExactClassName(
                "cy.jdkdigital.productivefarming.common.block.MushroomGrowthBlock") == PlantKind.PF_EVERYTHING,
                "PF mushroom growth");
        check(PlantClassifier.classifyExactClassName(
                "cy.jdkdigital.productivefarming.common.block.AttachedFencedStemBlock") == PlantKind.EXCLUDED,
                "PF attached fenced stem excluded");

        // Productive Trees & Fruitful Fun
        check(PlantClassifier.classifyExactClassName(
                "cy.jdkdigital.productivetrees.common.block.ProductiveFruitBlock") == PlantKind.PT_FRUIT_LEAF,
                "PT fruit leaves");
        check(PlantClassifier.classifyExactClassName(
                "cy.jdkdigital.productivetrees.common.block.ProductiveDrippyFruitBlock") == PlantKind.GROWTH_ONLY_PLANT,
                "PT drippy fruit leaves growth-only");
        check(PlantClassifier.classifyExactClassName(
                "snownee.fruits.block.FruitLeavesBlock") == PlantKind.FF_FRUIT_LEAF,
                "FF fruit leaves");
        check(PlantClassifier.classifyExactClassName(
                "snownee.fruits.pomegranate.block.HangingFruitLeavesBlock") == PlantKind.GROWTH_ONLY_PLANT,
                "FF hanging fruit leaves growth-only");
        check(PlantClassifier.classifyExactClassName(
                "snownee.fruits.pomegranate.block.HangingFruitBlock") == PlantKind.FF_HANGING_FRUIT,
                "FF hanging pomegranate");

        // Croptopia, Farmer's Delight, Bakeries, Sushi, XP Obelisk, Occultism, Croparium, GrowableOres
        check(PlantClassifier.classifyExactClassName(
                "com.epherical.croptopia.blocks.CroptopiaCropBlock") == PlantKind.CROPTOPIA_FIELD,
                "Croptopia field");
        check(PlantClassifier.classifyExactClassName(
                "com.epherical.croptopia.blocks.LeafCropBlock") == PlantKind.CROPTOPIA_LEAF,
                "Croptopia leaf");
        check(PlantClassifier.classifyExactClassName(
                "vectorwing.farmersdelight.common.block.TomatoBlock") == PlantKind.FD_TOMATO,
                "FD tomato");
        check(PlantClassifier.classifyExactClassName(
                "vectorwing.farmersdelight.common.block.RicePaniclesBlock") == PlantKind.FD_RICE_PANICLES,
                "FD rice panicles");
        check(PlantClassifier.classifyExactClassName(
                "vectorwing.farmersdelight.common.block.MushroomColonyBlock") == PlantKind.FD_MUSHROOM_COLONY,
                "FD mushroom colony");
        check(PlantClassifier.classifyExactClassName(
                "vectorwing.farmersdelight.common.block.BuddingTomatoBlock") == PlantKind.GROWTH_ONLY_PLANT,
                "FD budding tomato growth-only");
        check(PlantClassifier.classifyExactClassName(
                "vectorwing.farmersdelight.common.block.RiceBlock") == PlantKind.GROWTH_ONLY_PLANT,
                "FD rice base growth-only");
        check(PlantClassifier.classifyExactClassName(
                "com.renyigesai.bakeries.common.blocks.ReapCropBlock") == PlantKind.BAKERIES_REAP,
                "Bakeries reap crop");
        check(PlantClassifier.classifyExactClassName(
                "com.buuz135.sushigocrafting.block.plant.AvocadoLeavesBlock") == PlantKind.SUSHI_AVOCADO_LEAF,
                "Sushi avocado leaves");
        check(PlantClassifier.classifyExactClassName(
                "com.notker.xp_storage.blocks.XpBerrieBushBlock") == PlantKind.XP_BERRY_BUSH,
                "XP berry bush");
        check(PlantClassifier.classifyExactClassName(
                "com.klikli_dev.occultism.common.block.crops.ReplantableCropsBlock") == PlantKind.OCCULTISM_REPLANTABLE,
                "Occultism crop");
        check(PlantClassifier.classifyExactClassName(
                "cn.cp.lib.block.SeaHeartCropBlock") == PlantKind.CROPARIUM_MARINE,
                "Croparium marine crop");
        check(PlantClassifier.classifyExactClassName(
                "com.skniro.growableores.block.init.GrowableOreCaneBlock") == PlantKind.GROWABLE_ORE_CANE,
                "Growable Ores cane");
        check(PlantClassifier.classifyExactClassName(
                "net.regions_unexplored.block.type.leaves.AppleLeavesBlock") == PlantKind.RU_APPLE_LEAF,
                "RU apple leaves");
        check(PlantClassifier.classifyExactClassName(
                "net.regions_unexplored.block.type.food.DuskmelonBlock") == PlantKind.RU_DUSKMELON,
                "RU duskmelon");
        check(PlantClassifier.classifyExactClassName(
                "com.yungnickyoung.minecraft.yungscavebiomes.block.PricklyPeachCactusBlock")
                == PlantKind.YCB_PRICKLY_PEACH, "YCB prickly peach");
        check(PlantClassifier.classifyExactClassName(
                "com.pockyl.hextale.garden.CrystalCaneBlock") == PlantKind.HEXTALE_CRYSTAL_CANE,
                "Hextale crystal cane");
        check(PlantClassifier.classifyExactClassName(
                "com.stevekung.fishofthieves.block.PomegranatePlantBlock") == PlantKind.FOT_POMEGRANATE,
                "FoT pomegranate");
        check(PlantClassifier.classifyExactClassName(
                "com.stevekung.fishofthieves.block.TallPomegranatePlantBlock") == PlantKind.FOT_TALL_POMEGRANATE,
                "FoT tall pomegranate");
        check(PlantClassifier.classifyExactClassName(
                "com.stevekung.fishofthieves.block.PineappleCropBlock") == PlantKind.FOT_PINEAPPLE,
                "FoT pineapple");
        check(PlantClassifier.classifyExactClassName(
                "com.stevekung.fishofthieves.block.AbstractMangoFruitBlock") == PlantKind.FOT_TREE_FRUIT,
                "FoT mango");
        check(PlantClassifier.classifyExactClassName(
                "com.stevekung.fishofthieves.block.CoconutFruitBlock") == PlantKind.FOT_TREE_FRUIT,
                "FoT coconut");
        check(PlantClassifier.classifyExactClassName(
                "com.stevekung.fishofthieves.block.BananaClusterPlantBlock") == PlantKind.FOT_BANANA,
                "FoT banana");
        pass("Exact modded plant classifications");
    }

    private static void testRealSubclassHierarchies(Path modsDir) throws Exception {
        // Verify full subclass inheritance chains using real mod JARs from TEST (no class init).
        List<Path> modJars = List.of(
                modsDir.resolve("productivefarming-26.1.2-0.14.1.jar"),
                modsDir.resolve("productivetrees-26.1.2-1.3.1.jar"),
                modsDir.resolve("FruitfulFun-mc26.1-NeoForge-26.1.1.jar"),
                modsDir.resolve("FarmersDelight-26.1.2-1.3.3-fix8.jar"),
                modsDir.resolve("croptopia-neoforge-26.1.2-4.3.2.jar"),
                modsDir.resolve("bakeries-neoforge-26.1.2-1.0.0.jar"),
                modsDir.resolve("sushigocrafting-26.1.2-0.6.7.jar"),
                modsDir.resolve("MysticalAgriculture-26.1.2-9.0.11.jar"),
                modsDir.resolve("essenceindustry-0.9.13-26.1.2.jar"),
                modsDir.resolve("regions-unexplored-0.7.0+beta4-neoforge-26.1.jar"),
                modsDir.resolve("stellaris-26.1.2-neoforge-2.0.11.jar"),
                modsDir.resolve("fish_of_thieves-mc26.1.2-v26.1.2.3.2-neoforge.jar"),
                modsDir.resolve("hextale-neoforge-26.1.2-1.10.1.jar"),
                modsDir.resolve("Ecologics-NeoFab-26.1.2-2.5.9.jar"),
                modsDir.resolve("oritech-2.0.0-exp15.jar"),
                modsDir.resolve("GrowableOres-3.8.0-26.1.2-NeoForge.jar"),
                modsDir.resolve("xp_obelisk-neoforge-0.6.0+26.1.2.jar"),
                modsDir.resolve("occultism-26.1.2-neoforge-1.266.3.jar"),
                modsDir.resolve("YungsCaveBiomes-26.1.2-NeoForge-4.1.1.jar")
        );
        URL[] urls = new URL[modJars.size()];
        for (int i = 0; i < modJars.size(); i++) {
            check(Files.isRegularFile(modJars.get(i)), "missing mod jar " + modJars.get(i).getFileName());
            urls[i] = modJars.get(i).toUri().toURL();
        }
        try (URLClassLoader cl = new URLClassLoader(urls, HarvestBand126OfflineTest.class.getClassLoader())) {
            Map<String, PlantKind> expected = new HashMap<>();
            expected.put("cy.jdkdigital.productivefarming.common.block.GrainCropBlock", PlantKind.PF_FIELD_CROP);
            expected.put("cy.jdkdigital.productivefarming.common.block.FastCropBlock", PlantKind.PF_FIELD_CROP);
            expected.put("cy.jdkdigital.productivefarming.common.block.HerbBlock", PlantKind.PF_FIELD_CROP);
            expected.put("cy.jdkdigital.productivefarming.common.block.DoubleGrainCropBlock", PlantKind.PF_DOUBLE_CROP);
            expected.put("cy.jdkdigital.productivefarming.common.block.WaterCropBlock", PlantKind.PF_DOUBLE_CROP);
            expected.put("cy.jdkdigital.productivefarming.common.block.TrellisLeafBlock", PlantKind.PF_EVERYTHING);
            expected.put("cy.jdkdigital.productivefarming.common.block.VerticalTrellisLeafBlock", PlantKind.PF_EVERYTHING);
            expected.put("cy.jdkdigital.productivefarming.common.block.VineLeafBlock", PlantKind.PF_EVERYTHING);
            expected.put("cy.jdkdigital.productivefarming.common.block.BerryBushBlock", PlantKind.PF_EVERYTHING);
            expected.put("cy.jdkdigital.productivefarming.common.block.FencedStemBlock", PlantKind.EXCLUDED);
            expected.put("cy.jdkdigital.productivetrees.common.block.ProductiveDanglerFruitBlock", PlantKind.PT_FRUIT_LEAF);
            expected.put("cy.jdkdigital.productivetrees.common.block.ProductiveDroppyFruitBlock", PlantKind.PT_FRUIT_LEAF);
            expected.put("cy.jdkdigital.productivetrees.common.block.ProductiveDrippyFruitBlock", PlantKind.GROWTH_ONLY_PLANT);
            expected.put("snownee.fruits.cherry.block.CherryLeavesBlock", PlantKind.FF_FRUIT_LEAF);
            expected.put("snownee.fruits.pomegranate.block.HangingFruitLeavesBlock", PlantKind.GROWTH_ONLY_PLANT);
            expected.put("vectorwing.farmersdelight.common.block.TomatoVineBlock", PlantKind.FD_TOMATO);
            expected.put("vectorwing.farmersdelight.common.block.HangingTomatoBlock", PlantKind.FD_TOMATO);
            expected.put("vectorwing.farmersdelight.common.block.CabbageBlock", PlantKind.GENERIC_FIELD_CROP);
            expected.put("vectorwing.farmersdelight.common.block.OnionBlock", PlantKind.GENERIC_FIELD_CROP);
            expected.put("com.epherical.croptopia.blocks.TallCropBlock", PlantKind.CROPTOPIA_FIELD);
            expected.put("com.epherical.croptopia.blocks.LeafCropBlock", PlantKind.CROPTOPIA_LEAF);
            expected.put("com.renyigesai.bakeries.common.blocks.CoffeePlantBlock", PlantKind.BAKERIES_REAP);
            expected.put("com.renyigesai.bakeries.common.blocks.TomatoBlock", PlantKind.BAKERIES_REAP);
            expected.put("com.renyigesai.bakeries.common.blocks.TaroBlock", PlantKind.BAKERIES_REAP);
            expected.put("com.buuz135.sushigocrafting.block.plant.CustomCropBlock", PlantKind.GENERIC_FIELD_CROP);
            expected.put("com.buuz135.sushigocrafting.block.plant.WaterCropBlock", PlantKind.GENERIC_FIELD_CROP);
            expected.put("com.blakebr0.mysticalagriculture.block.MysticalCropBlock", PlantKind.GENERIC_FIELD_CROP);
            expected.put("com.blakebr0.mysticalagriculture.block.InferiumCropBlock", PlantKind.GENERIC_FIELD_CROP);
            expected.put("com.neolena.essenceindustry.compat.mysticalagriculture.LightIndependentMysticalCropBlock",
                    PlantKind.GENERIC_FIELD_CROP);
            expected.put("net.regions_unexplored.block.type.food.SalmonBerryBushBlock", PlantKind.SWEET_BERRY_BUSH);
            expected.put("org.exodusstudio.stellaris.common.blocks.MoonVine", PlantKind.CAVE_VINES);
            expected.put("org.exodusstudio.stellaris.common.blocks.MoonVinesPlant", PlantKind.CAVE_VINES);
            expected.put("com.stevekung.fishofthieves.block.MangoFruitBlock", PlantKind.FOT_TREE_FRUIT);
            expected.put("com.stevekung.fishofthieves.block.HangingMangoFruitBlock", PlantKind.FOT_TREE_FRUIT);
            expected.put("com.pockyl.hextale.garden.GardenCropBlock", PlantKind.GENERIC_FIELD_CROP);
            expected.put("samebutdifferent.ecologics.block.PricklyPearBlock", PlantKind.GENERIC_FIELD_CROP);
            expected.put("rearth.oritech.block.blocks.arcane.SoulFlowersBlock", PlantKind.GENERIC_FIELD_CROP);

            for (Map.Entry<String, PlantKind> entry : expected.entrySet()) {
                Class<?> cls = Class.forName(entry.getKey(), false, cl);
                PlantKind actual = PlantClassifier.classifyClass(cls);
                check(actual == entry.getValue(),
                        entry.getKey() + " expected " + entry.getValue() + " got " + actual);
            }
        }
        pass("Real-JAR subclass inheritance classification (" + 37 + " modded subclasses)");
    }

    private static void testModeAndGrowthFiltering() {
        // CROPS mode allows field crops, excludes bushes/trellises/fruit leaves/canes/colonies
        for (PlantKind fieldKind : List.of(
                PlantKind.PF_FIELD_CROP,
                PlantKind.PF_DOUBLE_CROP,
                PlantKind.CROPARIUM_MARINE,
                PlantKind.CROPTOPIA_FIELD,
                PlantKind.FD_RICE_PANICLES,
                PlantKind.BAKERIES_REAP,
                PlantKind.OCCULTISM_REPLANTABLE,
                PlantKind.FOT_PINEAPPLE,
                PlantKind.VANILLA_PITCHER,
                PlantKind.GENERIC_FIELD_CROP)) {
            check(PlantClassifier.isAllowedInMode(fieldKind, BandMode.CROPS), fieldKind + " allowed in CROPS");
            check(PlantClassifier.isAllowedInMode(fieldKind, BandMode.EVERYTHING), fieldKind + " allowed in EVERYTHING");
            check(!PlantClassifier.isAllowedInMode(fieldKind, BandMode.GATHER), fieldKind + " blocked in GATHER");
        }
        for (PlantKind everythingOnly : List.of(
                PlantKind.PF_EVERYTHING,
                PlantKind.CROPTOPIA_LEAF,
                PlantKind.FD_TOMATO,
                PlantKind.FD_MUSHROOM_COLONY,
                PlantKind.XP_BERRY_BUSH,
                PlantKind.PT_FRUIT_LEAF,
                PlantKind.FF_FRUIT_LEAF,
                PlantKind.FF_HANGING_FRUIT,
                PlantKind.SUSHI_AVOCADO_LEAF,
                PlantKind.RU_APPLE_LEAF,
                PlantKind.RU_DUSKMELON,
                PlantKind.SWEET_BERRY_BUSH,
                PlantKind.CAVE_VINES,
                PlantKind.YCB_PRICKLY_PEACH,
                PlantKind.HEXTALE_CRYSTAL_CANE,
                PlantKind.FOT_POMEGRANATE,
                PlantKind.FOT_TALL_POMEGRANATE,
                PlantKind.FOT_TREE_FRUIT,
                PlantKind.FOT_BANANA,
                PlantKind.GROWABLE_ORE_CANE,
                PlantKind.TALL_CANE,
                PlantKind.GENERIC_EVERYTHING_CROP)) {
            check(!PlantClassifier.isAllowedInMode(everythingOnly, BandMode.CROPS),
                    everythingOnly + " blocked in CROPS");
            check(PlantClassifier.isAllowedInMode(everythingOnly, BandMode.EVERYTHING),
                    everythingOnly + " allowed in EVERYTHING");
            check(!PlantClassifier.isAllowedInMode(everythingOnly, BandMode.GATHER),
                    everythingOnly + " blocked in GATHER");
        }
        check(!PlantClassifier.isAllowedInMode(PlantKind.EXCLUDED, BandMode.EVERYTHING), "EXCLUDED never harvested");
        check(!PlantClassifier.isAllowedInMode(PlantKind.GROWTH_ONLY_PLANT, BandMode.EVERYTHING),
                "GROWTH_ONLY_PLANT never harvested");
        check(PlantKind.GROWABLE_ORE_CANE.growthEligible, "GrowableOreCane growth eligible");
        check(!PlantKind.TALL_CANE.growthEligible, "Vanilla cane/bamboo not growth-budgeted");
        check(PlantKind.PF_DOUBLE_CROP.redirectUpperToLower, "DoubleCrop redirects upper -> lower");
        check(PlantKind.FOT_TALL_POMEGRANATE.redirectUpperToLower, "TallPomegranate redirects upper -> lower");
        check(PlantKind.FOT_PINEAPPLE.redirectUpperToLower, "Pineapple redirects upper -> lower");
        pass("Mode separation & double-plant rules");
    }

    private static void testMixinConfigAndBytecode(Path companionJar) throws Exception {
        try (ZipFile outer = new ZipFile(companionJar.toFile())) {
            ZipEntry runtimeEntry = outer.getEntry("META-INF/jarjar/reforging-compatibility-runtime-1.0.26.jar");
            check(runtimeEntry != null, "nested runtime 1.0.26 jar present");
            Path tmpRuntime = Files.createTempFile("rf-runtime-126-", ".jar");
            try {
                try (InputStream in = outer.getInputStream(runtimeEntry)) {
                    Files.write(tmpRuntime, in.readAllBytes());
                }
                try (ZipFile rt = new ZipFile(tmpRuntime.toFile())) {
                    ZipEntry cfg = rt.getEntry("reforging_harvest_band.mixins.json");
                    check(cfg != null, "reforging_harvest_band.mixins.json present");
                    String json = new String(rt.getInputStream(cfg).readAllBytes());
                    check(json.contains("\"HarvestBandItemMixin\""), "mixin listed in config");
                    check(json.contains("\"net.latrox.reforging.harvestband.HarvestBandMixinPlugin\""),
                            "plugin listed in config");

                    ZipEntry toml = rt.getEntry("META-INF/neoforge.mods.toml");
                    check(toml != null, "neoforge.mods.toml present");
                    String tomlStr = new String(rt.getInputStream(toml).readAllBytes());
                    check(tomlStr.contains("modId=\"reforging_harvest_band\""), "modId registered");
                    check(tomlStr.contains("config=\"reforging_harvest_band.mixins.json\""), "mixin config registered");
                    check(tomlStr.contains("versionRange=\"[1.0.1,1.1)\""), "forsaken_relics version range present");

                    ZipEntry mixinClass = rt.getEntry(
                            "net/latrox/reforging/harvestband/mixin/HarvestBandItemMixin.class");
                    check(mixinClass != null, "HarvestBandItemMixin class present");
                    ClassNode cn = parse(rt.getInputStream(mixinClass).readAllBytes());
                    for (MethodNode m : cn.methods) {
                        check(!m.name.startsWith("lambda$"),
                                "no synthetic lambda methods in @Pseudo mixin: " + m.name);
                    }
                    check(rt.getEntry("net/latrox/reforging/harvestband/HarvestBandCompatMod.class") != null,
                            "HarvestBandCompatMod present");
                    check(rt.getEntry("net/latrox/reforging/harvestband/HarvestBandCompat.class") != null,
                            "HarvestBandCompat present");
                    check(rt.getEntry("net/latrox/reforging/harvestband/PlantClassifier.class") != null,
                            "PlantClassifier present");
                }
            } finally {
                Files.deleteIfExists(tmpRuntime);
            }
        }
        pass("Companion 1.0.26 JAR & Mixin bytecode verification");
    }

    private static void testForsakenRelicsStructuralGuard(Path modsDir) throws Exception {
        Path frJar = modsDir.resolve("forsaken_relics-26.1.2-1.0.1.jar");
        check(Files.isRegularFile(frJar), "Forsaken Relics jar exists in TEST");

        // 1. Real Forsaken Relics jar passes shouldApply and structural checks.
        try (URLClassLoader frCl = new URLClassLoader(new URL[]{frJar.toUri().toURL()}, null)) {
            check(HarvestBandMixinPlugin.shouldApply(frCl, HarvestBandMixinPlugin.TARGET),
                    "real Forsaken Relics jar passes shouldApply");
        }

        // 2. Absent Forsaken Relics returns false cleanly.
        try (URLClassLoader emptyCl = new URLClassLoader(new URL[0], null)) {
            check(!HarvestBandMixinPlugin.shouldApply(emptyCl, HarvestBandMixinPlugin.TARGET),
                    "absent Forsaken Relics cleanly skips mixin");
        }

        // 3. Mutated HarvestBandItem missing tick() fails closed.
        ClassNode broken = new ClassNode();
        broken.visit(Opcodes.V25, Opcodes.ACC_PUBLIC, "com/forsakenrelics/HarvestBandItem", null,
                "java/lang/Object", null);
        broken.fields.add(new FieldNode(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC, "LAST_TICK",
                "Ljava/util/Map;", null, null));
        ClassWriter cw = new ClassWriter(0);
        broken.accept(cw);
        boolean threw = false;
        try {
            HarvestBandMixinPlugin.verifyTarget(cw.toByteArray());
        } catch (IllegalStateException expected) {
            threw = true;
        }
        check(threw, "mutated HarvestBandItem without tick() fails closed");
        pass("Forsaken Relics structural guard (pass + absent + fail-closed)");
    }

    private static void testCrossModBytecodeContracts(Path modsDir) throws Exception {
        // Verify every reflectively invoked mod class/method/field exists with exact descriptor in real TEST jars.
        verifyClassContract(modsDir.resolve("cp_lib-5.1.6-beta-neoforge-26.1.2.jar"),
                "cn/cp/lib/procedures/HarvestCropAndDropProcedure.class",
                List.of("execute:(Lnet/minecraft/world/level/LevelAccessor;DDDLnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/entity/Entity;)V"),
                List.of());
        verifyClassContract(modsDir.resolve("cp_lib-5.1.6-beta-neoforge-26.1.2.jar"),
                "cn/cp/lib/block/SeaHeartCropBlock.class",
                List.of("useWithoutItem:(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/phys/BlockHitResult;)Lnet/minecraft/world/InteractionResult;"),
                List.of());
        verifyClassContract(modsDir.resolve("productivefarming-26.1.2-0.14.1.jar"),
                "cy/jdkdigital/productivefarming/common/block/ProductiveCropBlock.class",
                List.of("getHarvestedAge:()I",
                        "postHarvest:(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/entity/player/Player;)V",
                        "useWithoutItem:(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/phys/BlockHitResult;)Lnet/minecraft/world/InteractionResult;"),
                List.of());
        verifyClassContract(modsDir.resolve("productivefarming-26.1.2-0.14.1.jar"),
                "cy/jdkdigital/productivefarming/common/block/AttachedFencedStemBlock.class",
                List.of(),
                List.of("fruit:Lnet/minecraft/resources/ResourceKey;"));
        verifyClassContract(modsDir.resolve("productivetrees-26.1.2-1.3.1.jar"),
                "cy/jdkdigital/productivetrees/common/block/ProductiveFruitBlock.class",
                List.of("isMaxAge:(Lnet/minecraft/world/level/block/state/BlockState;)Z"),
                List.of());
        verifyClassContract(modsDir.resolve("FruitfulFun-mc26.1-NeoForge-26.1.1.jar"),
                "snownee/fruits/block/FruitLeavesBlock.class",
                List.of("hasFruit:(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;)Z"),
                List.of("type:Lnet/minecraft/core/Holder;"));
        verifyClassContract(modsDir.resolve("FruitfulFun-mc26.1-NeoForge-26.1.1.jar"),
                "snownee/fruits/FruitType.class",
                List.of(),
                List.of("fruit:Ljava/util/function/Supplier;"));
        verifyClassContract(modsDir.resolve("FruitfulFun-mc26.1-NeoForge-26.1.1.jar"),
                "snownee/fruits/pomegranate/block/HangingFruitBlock.class",
                List.of("useWithoutItem:(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/phys/BlockHitResult;)Lnet/minecraft/world/InteractionResult;"),
                List.of());
        verifyClassContract(modsDir.resolve("fish_of_thieves-mc26.1.2-v26.1.2.3.2-neoforge.jar"),
                "com/stevekung/fishofthieves/block/PomegranatePlantBlock.class",
                List.of("pick:(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/entity/Entity;)Lnet/minecraft/world/InteractionResult;"),
                List.of());
        verifyClassContract(modsDir.resolve("fish_of_thieves-mc26.1.2-v26.1.2.3.2-neoforge.jar"),
                "com/stevekung/fishofthieves/block/TallPomegranatePlantBlock.class",
                List.of("pick:(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/entity/Entity;)Lnet/minecraft/world/InteractionResult;"),
                List.of());
        verifyClassContract(modsDir.resolve("quality_food-26.1.2-2.4.7.jar"),
                "de/cadentem/quality_food/util/DropData.class",
                List.of("<init>:(Lde/cadentem/quality_food/core/codecs/Quality;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/level/block/state/BlockState;)V"),
                List.of("CURRENT:Ljava/lang/ThreadLocal;"));
        verifyClassContract(modsDir.resolve("quality_food-26.1.2-2.4.7.jar"),
                "de/cadentem/quality_food/core/attachments/LevelData.class",
                List.of("get:(Lnet/minecraft/world/level/LevelAccessor;Lnet/minecraft/core/BlockPos;Z)Lde/cadentem/quality_food/core/codecs/Quality;"),
                List.of());
        verifyClassContract(modsDir.resolve("sushigocrafting-26.1.2-0.6.7.jar"),
                "com/buuz135/sushigocrafting/block/plant/AvocadoLeavesBlock.class",
                List.of("useItemOn:(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/InteractionHand;Lnet/minecraft/world/phys/BlockHitResult;)Lnet/minecraft/world/InteractionResult;"),
                List.of("STAGE:Lnet/minecraft/world/level/block/state/properties/IntegerProperty;"));
        verifyClassContract(modsDir.resolve("MysticalAgriculture-26.1.2-9.0.11.jar"),
                "com/blakebr0/mysticalagriculture/block/MysticalCropBlock.class",
                List.of("isBonemealSuccess:(Lnet/minecraft/world/level/Level;Lnet/minecraft/util/RandomSource;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)Z"),
                List.of());
        pass("Cross-mod reflective bytecode contracts verified against real TEST JARs");
    }

    private static void verifyClassContract(
            Path jarPath, String entryName, List<String> requiredMethods, List<String> requiredFields)
            throws IOException {
        check(Files.isRegularFile(jarPath), "missing mod jar " + jarPath.getFileName());
        try (ZipFile zf = new ZipFile(jarPath.toFile())) {
            ZipEntry entry = zf.getEntry(entryName);
            check(entry != null, "missing class " + entryName + " in " + jarPath.getFileName());
            ClassNode cn = parse(zf.getInputStream(entry).readAllBytes());
            Map<String, MethodNode> methods = new HashMap<>();
            for (MethodNode m : cn.methods) {
                methods.put(m.name + ":" + m.desc, m);
            }
            for (String req : requiredMethods) {
                check(methods.containsKey(req), "missing method " + req + " in " + entryName);
            }
            Map<String, FieldNode> fields = new HashMap<>();
            for (FieldNode f : cn.fields) {
                fields.put(f.name + ":" + f.desc, f);
            }
            for (String req : requiredFields) {
                check(fields.containsKey(req), "missing field " + req + " in " + entryName);
            }
        }
    }

    private static ClassNode parse(byte[] bytes) {
        ClassNode cn = new ClassNode();
        new ClassReader(new ByteArrayInputStream(bytes).readAllBytes()).accept(cn, ClassReader.SKIP_DEBUG);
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
