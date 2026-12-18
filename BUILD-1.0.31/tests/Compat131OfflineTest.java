import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import net.latrox.reforging.animalcompat.AnimalTroughCompat;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;

public final class Compat131OfflineTest {
    private static int checks = 0;

    private static void check(boolean cond, String msg) {
        if (!cond) {
            throw new AssertionError("FAILED: " + msg);
        }
        checks++;
    }

    public static void main(String[] args) throws Exception {
        Path companionJar = Path.of(args[0]);
        Path testModsDir = Path.of(args[1]);

        // 1. Verify AnimalTroughCompat ID matching logic
        check(AnimalTroughCompat.isSupportedTroughId("animal_feeding_trough:feeding_trough"), "upstream trough id accepted");
        check(AnimalTroughCompat.isSupportedTroughId("smartfeedingtroughs:smart_trough"), "smart trough id accepted");
        check(!AnimalTroughCompat.isSupportedTroughId("minecraft:chest"), "chest rejected");
        check(!AnimalTroughCompat.isSupportedTroughId(null), "null rejected");

        // 2. Verify real Animal Weights JAR has exact HabitatScanner target methods
        Path awJar = testModsDir.resolve("animalweights-26.1.2-NeoForge-1.2.1.jar");
        try (ZipFile zf = new ZipFile(awJar.toFile())) {
            ZipEntry entry = zf.getEntry("com/leclowndu93150/animalweights/habitat/HabitatScanner.class");
            check(entry != null, "HabitatScanner.class present in animalweights JAR");
            ClassNode node = new ClassNode();
            try (InputStream in = zf.getInputStream(entry)) {
                new ClassReader(in.readAllBytes()).accept(node, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            }
            boolean hasIs = false;
            boolean hasEat = false;
            for (MethodNode m : node.methods) {
                if ("isFeedingTroughWithFood".equals(m.name)
                    && "(Lnet/minecraft/world/entity/animal/Animal;Lnet/minecraft/world/level/block/entity/BlockEntity;)Z".equals(m.desc)) {
                    hasIs = true;
                }
                if ("eatFromFeedingTrough".equals(m.name)
                    && "(Lnet/minecraft/world/entity/animal/Animal;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;)V".equals(m.desc)) {
                    hasEat = true;
                }
            }
            check(hasIs, "HabitatScanner.isFeedingTroughWithFood exact descriptor match");
            check(hasEat, "HabitatScanner.eatFromFeedingTrough exact descriptor match");
        }

        // 3. Verify real Smart Feeding Troughs JAR SmartFeedingTroughBlockEntity implements WorldlyContainer (Container)
        Path sftJar = testModsDir.resolve("smartfeedingtroughs-neoforge-26.1.2-1.2.0.jar");
        try (ZipFile zf = new ZipFile(sftJar.toFile())) {
            ZipEntry entry = zf.getEntry("io/drahlek/smartfeedingtroughs/blocks/entity/SmartFeedingTroughBlockEntity.class");
            check(entry != null, "SmartFeedingTroughBlockEntity.class present in smartfeedingtroughs JAR");
            ClassNode node = new ClassNode();
            try (InputStream in = zf.getInputStream(entry)) {
                new ClassReader(in.readAllBytes()).accept(node, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            }
            check(node.interfaces != null && node.interfaces.contains("net/minecraft/world/WorldlyContainer"),
                "SmartFeedingTroughBlockEntity implements WorldlyContainer");
        }

        // 4. Verify Companion 1.0.31 outer & nested runtime JAR packaging
        try (ZipFile zf = new ZipFile(companionJar.toFile())) {
            ZipEntry runtimeEntry = zf.getEntry("META-INF/jarjar/reforging-compatibility-runtime-1.0.31.jar");
            check(runtimeEntry != null, "Nested runtime 1.0.31 JAR present");
            check(zf.getEntry("META-INF/NOTICE-ReForging-1.0.31.txt") != null, "Notice 1.0.31 present");
            String mf = new String(zf.getInputStream(zf.getEntry("META-INF/MANIFEST.MF")).readAllBytes(), StandardCharsets.UTF_8);
            check(mf.contains("Implementation-Version: 1.0.31"), "Manifest version is 1.0.31");

            Path tmpRuntime = Path.of(System.getProperty("java.io.tmpdir"), "reforging-rt-131-test.jar");
            java.nio.file.Files.write(tmpRuntime, zf.getInputStream(runtimeEntry).readAllBytes());
            try (ZipFile rzf = new ZipFile(tmpRuntime.toFile())) {
                String toml = new String(rzf.getInputStream(rzf.getEntry("META-INF/neoforge.mods.toml")).readAllBytes(), StandardCharsets.UTF_8);
                check(toml.contains("modId=\"reforging_animal_compat\""), "mods.toml declares reforging_animal_compat");
                check(toml.contains("config=\"reforging_animal_compat.mixins.json\""), "mods.toml declares reforging_animal_compat.mixins.json");
                check(rzf.getEntry("reforging_animal_compat.mixins.json") != null, "mixin config bundled");
                check(rzf.getEntry("net/latrox/reforging/animalcompat/AnimalTroughCompat.class") != null, "AnimalTroughCompat.class bundled");
                check(rzf.getEntry("net/latrox/reforging/animalcompat/mixin/AnimalTroughMixinPlugin.class") != null, "AnimalTroughMixinPlugin.class bundled");
                check(rzf.getEntry("net/latrox/reforging/animalcompat/mixin/HabitatScannerTroughMixin.class") != null, "HabitatScannerTroughMixin.class bundled");
            } finally {
                java.nio.file.Files.deleteIfExists(tmpRuntime);
            }
        }

        System.out.println("Compat131OfflineTest PASS (" + checks + " checks)");
    }
}
