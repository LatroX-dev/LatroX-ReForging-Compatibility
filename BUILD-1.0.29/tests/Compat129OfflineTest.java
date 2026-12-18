import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;
import net.latrox.reforging.ae2curios.Ae2CuriosCompatProvider;
import net.neoforged.neoforgespi.transformation.ClassProcessor;
import net.neoforged.neoforgespi.transformation.ClassProcessorProvider;
import org.apache.maven.artifact.versioning.DefaultArtifactVersion;
import org.apache.maven.artifact.versioning.VersionRange;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.BasicValue;
import org.objectweb.asm.tree.analysis.BasicVerifier;

/**
 * Offline JDK 25 ASM structural, BasicVerifier, fail-closed, Maven VersionRange, and binary contract
 * verification for ReForging Companion 1.0.29 against AE2 26.1.15-beta, Kiwi 26.0.22+neoforge, and
 * wd's Selling Bin 2.0-NEOFORGE-26.1.2.
 */
public final class Compat129OfflineTest {
    private static int passed = 0;

    private static void check(boolean cond, String msg) {
        if (!cond) throw new AssertionError("FAIL: " + msg);
        passed++;
    }

    private static ClassNode readClass(ZipFile zf, String internalName, int flags) throws Exception {
        ZipEntry e = zf.getEntry(internalName + ".class");
        check(e != null, "Missing class " + internalName + " in " + zf.getName());
        byte[] bytes = zf.getInputStream(e).readAllBytes();
        ClassNode cn = new ClassNode();
        new ClassReader(bytes).accept(cn, flags);
        return cn;
    }

    private static boolean hasMethod(ClassNode cn, String name, String desc) {
        return cn.methods.stream().anyMatch(m -> m.name.equals(name) && m.desc.equals(desc));
    }

    private static boolean hasField(ClassNode cn, String name, String desc, int requiredFlags) {
        return cn.fields.stream().anyMatch(f -> f.name.equals(name) && f.desc.equals(desc) && (f.access & requiredFlags) == requiredFlags);
    }

    public static void main(String[] args) throws Exception {
        if (args.length < 2) {
            throw new IllegalArgumentException("Usage: Compat129OfflineTest <companion-1.0.29.jar> <test-mods-dir>");
        }
        Path companionJar = Path.of(args[0]);
        Path modsDir = Path.of(args[1]);
        Path ae2Jar = modsDir.resolve("appliedenergistics2-26.1.15-beta.jar");
        Path kiwiJar = modsDir.resolve("Kiwi-mc26.1.2-NeoForge-26.0.22.jar");
        Path sbJar = modsDir.resolve("selling_bin-2.0-neoforge-26.1.2.jar");
        check(Files.isRegularFile(companionJar), "Missing companion jar");
        check(Files.isRegularFile(ae2Jar), "Missing AE2 26.1.15-beta jar");
        check(Files.isRegularFile(kiwiJar), "Missing Kiwi 26.0.22 jar");
        check(Files.isRegularFile(sbJar), "Missing Selling Bin 2.0 jar");

        // 1. Test Ae2CuriosCompatProvider on real AE2 26.1.15-beta CuriosIntegration
        Ae2CuriosCompatProvider provider = new Ae2CuriosCompatProvider();
        ClassProcessor[] holder = new ClassProcessor[1];
        provider.createProcessors(new ClassProcessorProvider.Context(), p -> holder[0] = p);
        ClassProcessor proc = holder[0];
        check(proc != null, "Ae2CuriosCompatProvider did not emit processor");
        check(proc.handlesClass(new ClassProcessor.SelectionContext(Type.getObjectType(Ae2CuriosCompatProvider.Processor.TARGET), false)),
                "Processor must handle CuriosIntegration");
        check(!proc.handlesClass(new ClassProcessor.SelectionContext(Type.getObjectType("appeng/core/AppEng"), false)),
                "Processor must ignore unrelated classes");

        try (ZipFile zf = new ZipFile(ae2Jar.toFile())) {
            ClassNode cn = readClass(zf, Ae2CuriosCompatProvider.Processor.TARGET, 0);
            boolean rewrote = Ae2CuriosCompatProvider.Processor.rewrite(cn);
            check(rewrote, "Expected rewrite on AE2 26.1.15-beta CuriosIntegration");
            check(hasField(cn, "ITEM_HANDLER", "Lnet/neoforged/neoforge/capabilities/EntityCapability;",
                    Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC | Opcodes.ACC_FINAL),
                    "Restored ITEM_HANDLER field missing or wrong flags");
            // Verify emitted bytecode with ClassWriter(COMPUTE_MAXS) + ASM BasicVerifier
            ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
            cn.accept(cw);
            ClassNode verified = new ClassNode();
            new ClassReader(cw.toByteArray()).accept(verified, 0);
            Analyzer<BasicValue> analyzer = new Analyzer<>(new BasicVerifier());
            for (MethodNode mn : verified.methods) {
                analyzer.analyze(verified.name, mn);
            }
            passed++;

            // Idempotent no-op when ITEM_HANDLER already exists
            boolean second = Ae2CuriosCompatProvider.Processor.rewrite(verified);
            check(!second, "Second rewrite must be a clean NO_REWRITE no-op");
        }

        // Negative fail-closed test: mangled CuriosIntegration without getStack/forEachStack
        ClassNode bad = new ClassNode();
        bad.version = Opcodes.V25;
        bad.name = Ae2CuriosCompatProvider.Processor.TARGET;
        bad.superName = "java/lang/Object";
        boolean failedClosed = false;
        try {
            Ae2CuriosCompatProvider.Processor.rewrite(bad);
        } catch (IllegalStateException ex) {
            failedClosed = ex.getMessage().contains("refusing blind rewrite");
        }
        check(failedClosed, "Processor must fail closed on unrecognized CuriosIntegration shape");

        // 2. Extract nested runtime META-INF/neoforge.mods.toml
        String modsToml = null;
        try (ZipFile outer = new ZipFile(companionJar.toFile())) {
            ZipEntry rtEntry = outer.getEntry("META-INF/jarjar/reforging-compatibility-runtime-1.0.29.jar");
            check(rtEntry != null, "Missing nested runtime 1.0.29 jar");
            byte[] rtBytes = outer.getInputStream(rtEntry).readAllBytes();
            try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(rtBytes))) {
                ZipEntry e;
                while ((e = zis.getNextEntry()) != null) {
                    if (e.getName().equals("META-INF/neoforge.mods.toml")) {
                        modsToml = new String(zis.readAllBytes(), StandardCharsets.UTF_8);
                    }
                }
            }
        }
        check(modsToml != null, "Missing META-INF/neoforge.mods.toml in nested runtime");
        check(modsToml.contains("modId=\"kiwi\"\ntype=\"required\"\nversionRange=\"[26.0.21+neoforge,26.1)\""),
                "Missing updated kiwi range in neoforge.mods.toml");
        check(modsToml.contains("modId=\"selling_bin\"\ntype=\"required\"\nversionRange=\"[1.6-NEOFORGE-26.1.2,2.1)\""),
                "Missing updated selling_bin range in neoforge.mods.toml");

        // 3. Verify real Maven VersionRange matching used by NeoForge FML
        VersionRange kiwiRange = VersionRange.createFromVersionSpec("[26.0.21+neoforge,26.1)");
        check(kiwiRange.containsVersion(new DefaultArtifactVersion("26.0.21+neoforge")), "kiwiRange must accept 26.0.21+neoforge");
        check(kiwiRange.containsVersion(new DefaultArtifactVersion("26.0.22+neoforge")), "kiwiRange must accept 26.0.22+neoforge");
        check(!kiwiRange.containsVersion(new DefaultArtifactVersion("26.0.20+neoforge")), "kiwiRange must reject 26.0.20+neoforge");
        check(!kiwiRange.containsVersion(new DefaultArtifactVersion("26.1.0+neoforge")), "kiwiRange must reject 26.1.0+neoforge");

        VersionRange sbRange = VersionRange.createFromVersionSpec("[1.6-NEOFORGE-26.1.2,2.1)");
        check(sbRange.containsVersion(new DefaultArtifactVersion("1.6-NEOFORGE-26.1.2")), "sbRange must accept 1.6-NEOFORGE-26.1.2");
        check(sbRange.containsVersion(new DefaultArtifactVersion("2.0-NEOFORGE-26.1.2")), "sbRange must accept 2.0-NEOFORGE-26.1.2");
        check(!sbRange.containsVersion(new DefaultArtifactVersion("1.5-NEOFORGE-26.1.2")), "sbRange must reject 1.5-NEOFORGE-26.1.2");
        check(!sbRange.containsVersion(new DefaultArtifactVersion("2.1-NEOFORGE-26.1.2")), "sbRange must reject 2.1-NEOFORGE-26.1.2");

        // 4. Verify Kiwi 26.0.22 binary contracts
        try (ZipFile zf = new ZipFile(kiwiJar.toFile())) {
            readClass(zf, "snownee/kiwi/recipe/AlternativesIngredient", ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG);
            ClassNode customImpl = readClass(zf, "snownee/kiwi/recipe/CustomIngredientImpl", ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG);
            check(hasMethod(customImpl, "ingredient", "()Lsnownee/kiwi/recipe/CustomIngredient;"), "CustomIngredientImpl.ingredient() changed");
            ClassNode kiwiGo = readClass(zf, "snownee/kiwi/KiwiGO", ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG);
            check(hasMethod(kiwiGo, "getOrCreate", "()Ljava/lang/Object;"), "KiwiGO.getOrCreate() changed");
            ClassNode loaderOpts = readClass(zf, "snownee/kiwi/shadowed/org/yaml/snakeyaml/LoaderOptions", ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG);
            check(hasMethod(loaderOpts, "setAllowDuplicateKeys", "(Z)V"), "LoaderOptions.setAllowDuplicateKeys changed");
            readClass(zf, "snownee/kiwi/shadowed/org/yaml/snakeyaml/Yaml", ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG);
            readClass(zf, "snownee/kiwi/shadowed/org/yaml/snakeyaml/constructor/SafeConstructor", ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG);
        }

        // 5. Verify Selling Bin 2.0 binary contracts
        try (ZipFile zf = new ZipFile(sbJar.toFile())) {
            ClassNode sbProcs = readClass(zf, "com/wdiscute/sellingbin/processors/SBProcessors", ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG);
            check(hasField(sbProcs, "QUALITY_FOODS_PROCESSOR",
                    "Lnet/neoforged/neoforge/registries/DeferredHolder;",
                    Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC),
                    "SBProcessors.QUALITY_FOODS_PROCESSOR changed");
            check(hasMethod(sbProcs, "register",
                    "(Ljava/lang/String;Ljava/util/function/Supplier;)Lnet/neoforged/neoforge/registries/DeferredHolder;"),
                    "SBProcessors.register signature changed");
            ClassNode absProc = readClass(zf, "com/wdiscute/sellingbin/processors/AbstractProcessor", ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG);
            check(hasMethod(absProc, "codec", "()Lcom/mojang/serialization/MapCodec;"), "AbstractProcessor.codec changed");
            check(hasMethod(absProc, "getRegistryHolder", "()Lnet/neoforged/neoforge/registries/DeferredHolder;"), "AbstractProcessor.getRegistryHolder changed");
            check(hasMethod(absProc, "showDescriptionOnEmi", "()Z"), "AbstractProcessor.showDescriptionOnEmi changed");
            check(hasMethod(absProc, "getDescription", "()Ljava/util/List;"), "AbstractProcessor.getDescription changed");
            check(hasMethod(absProc, "addValue",
                    "(IILnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/level/block/entity/BlockEntity;Lnet/minecraft/world/entity/player/Player;)I"),
                    "AbstractProcessor.addValue changed");
        }

        System.out.println("ALL COMPANION 1.0.29 OFFLINE TESTS PASSED (" + passed + " checks)");
    }
}
