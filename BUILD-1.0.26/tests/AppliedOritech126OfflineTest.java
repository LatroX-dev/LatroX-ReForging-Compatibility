import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import net.latrox.reforging.oritechsplicer.AppliedOritechSplicerProvider;
import net.neoforged.neoforgespi.transformation.ClassProcessor;
import net.neoforged.neoforgespi.transformation.ClassProcessorProvider;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.ClassNode;

/**
 * Offline JDK 25 structural and hash-guard verification for Applied Oritech 1.0.9 + Oritech exp15
 * inside ReForging Companion 1.0.26.
 */
public final class AppliedOritech126OfflineTest {
    private static int passed = 0;

    public static void main(String[] args) throws Exception {
        if (args.length < 2) {
            throw new IllegalArgumentException(
                    "Usage: AppliedOritech126OfflineTest <companion-1.0.26.jar> <test-mods-dir>");
        }
        Path companionJar = Path.of(args[0]);
        Path modsDir = Path.of(args[1]);
        Path aoJar = modsDir.resolve("applied_oritech-1.0.9-26.1.2.jar");
        Path oritechJar = modsDir.resolve("oritech-2.0.0-exp15.jar");
        check(Files.isRegularFile(aoJar), "missing applied_oritech-1.0.9-26.1.2.jar");
        check(Files.isRegularFile(oritechJar), "missing oritech-2.0.0-exp15.jar");

        testEarlyProviderOnNative109(aoJar);
        testEarlyProviderFailClosedOnUnknownHash();
        testRuntimeNativeOriginalsMatch109(companionJar, aoJar, oritechJar);

        System.out.println("ALL " + passed + " AppliedOritech126OfflineTest CHECKS PASSED");
    }

    private static void testEarlyProviderOnNative109(Path aoJar) throws Exception {
        AppliedOritechSplicerProvider provider = new AppliedOritechSplicerProvider();
        ClassProcessor[] holder = new ClassProcessor[1];
        provider.createProcessors(new ClassProcessorProvider.Context(), p -> holder[0] = p);
        ClassProcessor processor = holder[0];
        check(processor != null, "provider did not emit processor");

        try (ZipFile zf = new ZipFile(aoJar.toFile())) {
            for (String target : new String[]{
                    AppliedOritechSplicerProvider.TARGET,
                    AppliedOritechSplicerProvider.NATIVE_OPERATION_TARGET
            }) {
                check(processor.handlesClass(new ClassProcessor.SelectionContext(Type.getObjectType(target), false)),
                        "expected processor to handle " + target);
                byte[] bytes = readEntry(zf, target + ".class");
                byte[] sha = MessageDigest.getInstance("SHA-256").digest(bytes);
                ClassNode cn = parse(bytes);
                String[] auditMsg = new String[1];
                ClassProcessor.TransformationContext tctx = new ClassProcessor.TransformationContext(
                        Type.getObjectType(target),
                        cn,
                        false,
                        (msg, details) -> auditMsg[0] = msg,
                        () -> sha);
                ClassProcessor.ComputeFlags flags = processor.processClass(tctx);
                check(flags == ClassProcessor.ComputeFlags.NO_REWRITE,
                        "expected NO_REWRITE for " + target + ", got " + flags);
                check(auditMsg[0] != null && auditMsg[0].contains("no compatibility rewrite needed"),
                        "missing native audit message for " + target);
            }
        }
        pass("AppliedOritechSplicerProvider accepts 1.0.9 WrapOperation mixins with NO_REWRITE");
    }

    private static void testEarlyProviderFailClosedOnUnknownHash() {
        AppliedOritechSplicerProvider.Processor processor = new AppliedOritechSplicerProvider.Processor();
        for (String target : new String[]{
                AppliedOritechSplicerProvider.TARGET,
                AppliedOritechSplicerProvider.NATIVE_OPERATION_TARGET
        }) {
            ClassNode dummy = new ClassNode();
            dummy.name = target;
            ClassProcessor.TransformationContext tctx = new ClassProcessor.TransformationContext(
                    Type.getObjectType(target),
                    dummy,
                    false,
                    (msg, details) -> {},
                    () -> new byte[]{1, 2, 3});
            boolean threw = false;
            try {
                processor.processClass(tctx);
            } catch (IllegalStateException expected) {
                threw = expected.getMessage() != null && expected.getMessage().contains("requires upstream review");
            }
            check(threw, "expected fail-closed IllegalStateException on unknown hash for " + target);
        }
        pass("AppliedOritechSplicerProvider fails closed on unreviewed hashes");
    }

    @SuppressWarnings("unchecked")
    private static void testRuntimeNativeOriginalsMatch109(Path companionJar, Path aoJar, Path oritechJar)
            throws Exception {
        Path nestedRuntime = Files.createTempFile("companion-runtime-", ".jar");
        try {
            try (ZipFile zf = new ZipFile(companionJar.toFile())) {
                ZipEntry rtEntry = zf.getEntry("META-INF/jarjar/reforging-compatibility-runtime-1.0.26.jar");
                check(rtEntry != null, "missing nested runtime jar");
                Files.write(nestedRuntime, zf.getInputStream(rtEntry).readAllBytes());
            }
            try (URLClassLoader cl = new URLClassLoader(
                    new URL[]{nestedRuntime.toUri().toURL(), aoJar.toUri().toURL(), oritechJar.toUri().toURL()},
                    AppliedOritech126OfflineTest.class.getClassLoader());
                 ZipFile zAo = new ZipFile(aoJar.toFile());
                 ZipFile zOr = new ZipFile(oritechJar.toFile())) {
                Class<?> compat = cl.loadClass("net.latrox.reforging.oritechsplicer.AppliedOritechSplicerCompat");
                var nativeOriginals = (java.util.Map<String, Set<String>>) compat.getField("NATIVE_ORIGINALS").get(null);
                check(nativeOriginals.size() == 11, "expected 11 entries in NATIVE_ORIGINALS");
                for (var entry : nativeOriginals.entrySet()) {
                    String path = entry.getKey();
                    ZipFile src = path.startsWith("com/java/beipuo/") ? zAo : zOr;
                    byte[] bytes = readEntry(src, path);
                    String actualSha = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
                    check(entry.getValue().contains(actualSha),
                            "NATIVE_ORIGINALS missing 1.0.9+exp15 sha for " + path + ": " + actualSha);
                }
            }
        } finally {
            Files.deleteIfExists(nestedRuntime);
        }
        pass("AppliedOritechSplicerCompat.NATIVE_ORIGINALS matches all 11 real 1.0.9 + exp15 class hashes");
    }

    private static byte[] readEntry(ZipFile zf, String name) throws IOException {
        ZipEntry e = zf.getEntry(name);
        check(e != null, "missing zip entry " + name);
        return zf.getInputStream(e).readAllBytes();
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
