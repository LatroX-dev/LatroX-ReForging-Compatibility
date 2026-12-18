import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.latrox.reforging.clientedge.ThaumaturgeDarkNodeGuardProvider;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.io.InputStream;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Offline JDK 25 verification for {@link ThaumaturgeDarkNodeGuardProvider} on the real
 * {@code NodeTypeBehavior.class} from Thaumaturge plus validation of the companion Paxi datapack
 * (Eerie biome spawn removal & normal Zombie Brain bonus drop).
 */
public final class ThaumaturgeDarkNodeGuardOfflineTest implements Opcodes {
    private static int passed = 0;

    private static void check(boolean cond, String msg) {
        if (!cond) {
            throw new AssertionError("FAIL: " + msg);
        }
        passed++;
    }

    public static void main(String[] args) throws Exception {
        Path thaumJar = Path.of(args[0]).toAbsolutePath();
        Path datapackDir = Path.of(args[1]).toAbsolutePath();

        // 1. Transform REAL NodeTypeBehavior.class from Thaumaturge JAR
        byte[] rawBytes;
        try (ZipFile zf = new ZipFile(thaumJar.toFile())) {
            ZipEntry entry = zf.getEntry("com/leclowndu93150/thaumaturge/content/aura/node/NodeTypeBehavior.class");
            check(entry != null, "NodeTypeBehavior.class must exist in Thaumaturge JAR");
            try (InputStream in = zf.getInputStream(entry)) {
                rawBytes = in.readAllBytes();
            }
            // Also verify real Thaumaturge IDs referenced by our Paxi datapack exist in the JAR
            check(zf.getEntry("data/thaumaturge/worldgen/biome/eerie.json") != null,
                    "Real eerie biome JSON must exist in Thaumaturge JAR");
            check(zf.getEntry("data/thaumaturge/loot_table/entities/brainy_zombie.json") != null,
                    "Real brainy_zombie loot table must exist in Thaumaturge JAR");
            check(zf.getEntry("data/thaumaturge/loot_table/entities/giant_brainy_zombie.json") != null,
                    "Real giant_brainy_zombie loot table must exist in Thaumaturge JAR");
            String brainyLoot = new String(
                    zf.getInputStream(zf.getEntry("data/thaumaturge/loot_table/entities/brainy_zombie.json")).readAllBytes(),
                    StandardCharsets.UTF_8);
            check(brainyLoot.contains("\"thaumaturge:brain\""),
                    "Real Thaumaturge Zombie Brain item ID must be thaumaturge:brain");
        }

        ClassNode node = new ClassNode();
        new ClassReader(rawBytes).accept(node, 0);

        int origTickInsns = countCodeInsns(findMethod(node, "tick"));
        int origTaintedInsns = countCodeInsns(findMethod(node, "tainted"));
        int origPureInsns = countCodeInsns(findMethod(node, "pure"));
        int origGuardInsns = countCodeInsns(findMethod(node, "spawnGuard"));
        check(origGuardInsns > 20, "Original spawnGuard must contain real spawn logic (got " + origGuardInsns + ")");

        boolean changed = ThaumaturgeDarkNodeGuardProvider.rewrite(node);
        check(changed, "First rewrite(NodeTypeBehavior) must return true");
        check(!ThaumaturgeDarkNodeGuardProvider.rewrite(node), "Second rewrite must be idempotent and return false");

        MethodNode guard = findMethod(node, "spawnGuard");
        check(countCodeInsns(guard) == 1, "Patched spawnGuard must have exactly 1 instruction (RETURN)");
        for (AbstractInsnNode insn : guard.instructions) {
            if (insn.getOpcode() >= 0) {
                check(insn.getOpcode() == RETURN, "Only opcode in spawnGuard must be RETURN");
            }
            check(!(insn instanceof MethodInsnNode), "Patched spawnGuard must make zero method calls");
        }
        check(countCodeInsns(findMethod(node, "tick")) == origTickInsns, "tick() must remain untouched");
        check(countCodeInsns(findMethod(node, "tainted")) == origTaintedInsns, "tainted() must remain untouched");
        check(countCodeInsns(findMethod(node, "pure")) == origPureInsns, "pure() must remain untouched");

        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        node.accept(cw);
        byte[] transformed = cw.toByteArray();

        // 2. Load transformed NodeTypeBehavior against REAL Thaumaturge/Minecraft classes under -Xverify:all
        try (OverrideLoader loader = new OverrideLoader(
                new URL[]{thaumJar.toUri().toURL()},
                ThaumaturgeDarkNodeGuardOfflineTest.class.getClassLoader(),
                "com.leclowndu93150.thaumaturge.content.aura.node.NodeTypeBehavior",
                transformed)) {
            Class<?> cls = loader.loadClass("com.leclowndu93150.thaumaturge.content.aura.node.NodeTypeBehavior");
            Class<?> serverLevel = loader.loadClass("net.minecraft.server.level.ServerLevel");
            Class<?> blockPos = loader.loadClass("net.minecraft.core.BlockPos");
            Class<?> randomSource = loader.loadClass("net.minecraft.util.RandomSource");
            Method spawnGuard = cls.getDeclaredMethod("spawnGuard", serverLevel, blockPos, randomSource);
            spawnGuard.setAccessible(true);
            spawnGuard.invoke(null, null, null, null);
            check(true, "Invoking patched spawnGuard(null, null, null) under -Xverify:all returned cleanly");
        }

        // 3. Validate Paxi datapack JSON files
        JsonObject mcmeta = JsonParser.parseString(
                Files.readString(datapackDir.resolve("pack.mcmeta"), StandardCharsets.UTF_8)).getAsJsonObject();
        check(mcmeta.has("pack"), "pack.mcmeta must contain pack block");

        JsonObject bm = JsonParser.parseString(Files.readString(
                datapackDir.resolve("data/reforging/neoforge/biome_modifier/remove_eerie_brainy_zombies.json"),
                StandardCharsets.UTF_8)).getAsJsonObject();
        check("neoforge:remove_spawns".equals(bm.get("type").getAsString()), "Biome modifier type must be neoforge:remove_spawns");
        check("thaumaturge:eerie".equals(bm.get("biomes").getAsString()), "Biome modifier must target thaumaturge:eerie");
        JsonArray entities = bm.getAsJsonArray("entity_types");
        check(entities.size() == 2, "Must remove both brainy_zombie and giant_brainy_zombie from eerie");
        check("thaumaturge:brainy_zombie".equals(entities.get(0).getAsString()), "First removed entity must be brainy_zombie");
        check("thaumaturge:giant_brainy_zombie".equals(entities.get(1).getAsString()), "Second removed entity must be giant_brainy_zombie");

        JsonObject glm = JsonParser.parseString(Files.readString(
                datapackDir.resolve("data/reforging/loot_modifiers/zombie_brain_normal_zombies.json"),
                StandardCharsets.UTF_8)).getAsJsonObject();
        check("neoforge:add_table".equals(glm.get("type").getAsString()), "GLM type must be neoforge:add_table");
        check("reforging:entities/zombie_brain_bonus".equals(glm.get("table").getAsString()), "GLM must target zombie_brain_bonus");
        check("minecraft:entities/zombie".equals(
                glm.getAsJsonArray("conditions").get(0).getAsJsonObject().get("loot_table_id").getAsString()),
                "GLM must condition on minecraft:entities/zombie");

        JsonObject loot = JsonParser.parseString(Files.readString(
                datapackDir.resolve("data/reforging/loot_table/entities/zombie_brain_bonus.json"),
                StandardCharsets.UTF_8)).getAsJsonObject();
        JsonObject entry = loot.getAsJsonArray("pools").get(0).getAsJsonObject()
                .getAsJsonArray("entries").get(0).getAsJsonObject();
        check("thaumaturge:brain".equals(entry.get("name").getAsString()), "Bonus loot entry must drop thaumaturge:brain");
        JsonArray conds = entry.getAsJsonArray("conditions");
        check("minecraft:killed_by_player".equals(conds.get(0).getAsJsonObject().get("condition").getAsString()),
                "Bonus drop must require killed_by_player");
        JsonObject chance = conds.get(1).getAsJsonObject();
        check(Math.abs(chance.get("unenchanted_chance").getAsDouble() - 0.1) < 1e-9,
                "Normal zombie unenchanted Zombie Brain drop chance must be 10%");

        System.out.println("ThaumaturgeDarkNodeGuardOfflineTest: " + passed + "/" + passed + " PASS");
    }

    private static MethodNode findMethod(ClassNode node, String name) {
        return node.methods.stream().filter(m -> m.name.equals(name)).findFirst().orElseThrow();
    }

    private static int countCodeInsns(MethodNode m) {
        int c = 0;
        for (AbstractInsnNode insn : m.instructions) {
            if (insn.getOpcode() >= 0) c++;
        }
        return c;
    }

    private static final class OverrideLoader extends URLClassLoader {
        private final String targetName;
        private final byte[] targetBytes;

        OverrideLoader(URL[] urls, ClassLoader parent, String targetName, byte[] targetBytes) {
            super(urls, parent);
            this.targetName = targetName;
            this.targetBytes = targetBytes;
        }

        @Override
        protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            if (targetName.equals(name)) {
                Class<?> existing = findLoadedClass(name);
                if (existing == null) {
                    existing = defineClass(name, targetBytes, 0, targetBytes.length);
                }
                if (resolve) resolveClass(existing);
                return existing;
            }
            return super.loadClass(name, resolve);
        }
    }
}
