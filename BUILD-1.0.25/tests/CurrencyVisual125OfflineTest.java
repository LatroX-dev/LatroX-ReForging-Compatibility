import java.io.*;
import java.security.*;
import java.util.*;
import java.util.zip.*;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import net.latrox.reforging.currency.CurrencyVisualProvider;
import net.latrox.reforging.clientedge.DailyShopRotationProvider;
import net.latrox.reforging.clientedge.EmbersRecipeTooltipFixProvider;
import net.neoforged.neoforgespi.transformation.ClassProcessor;

public final class CurrencyVisual125OfflineTest {
    private static void require(boolean cond, String msg) {
        if (!cond) throw new AssertionError(msg);
    }

    private static Map<String, byte[]> loadEmbersAndLdlib(File eqJar) throws Exception {
        Map<String, byte[]> classes = new LinkedHashMap<>();
        try (ZipFile z = new ZipFile(eqJar)) {
            Enumeration<? extends ZipEntry> en = z.entries();
            while (en.hasMoreElements()) {
                ZipEntry e = en.nextElement();
                if (e.getName().endsWith(".class")) {
                    try (InputStream in = z.getInputStream(e)) {
                        classes.put(e.getName().substring(0, e.getName().length() - 6), in.readAllBytes());
                    }
                } else if (e.getName().contains("ldlib2") && e.getName().endsWith(".jar")) {
                    byte[] jb;
                    try (InputStream in = z.getInputStream(e)) {
                        jb = in.readAllBytes();
                    }
                    try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(jb))) {
                        ZipEntry ze;
                        while ((ze = zis.getNextEntry()) != null) {
                            if (ze.getName().endsWith(".class")) {
                                classes.put(ze.getName().substring(0, ze.getName().length() - 6), zis.readAllBytes());
                            }
                        }
                    }
                }
            }
        }
        return classes;
    }

    public static void main(String[] args) throws Exception {
        require(args.length == 1, "Pass path to embersquesting-neoforge-26.1-1.11.0.jar");
        Map<String, byte[]> classes = loadEmbersAndLdlib(new File(args[0]));
        MessageDigest sha = MessageDigest.getInstance("SHA-256");

        // 1. Verify all 5 CurrencyVisualProvider targets on Ember's Questing 1.11.0 + bundled LDLib2
        for (String target : CurrencyVisualProvider.HASHES.keySet()) {
            byte[] bytes = classes.get(target);
            require(bytes != null, "Missing expected target class: " + target);
            byte[] digest = sha.digest(bytes);
            CurrencyVisualProvider.verify(target, digest);
            ClassNode cn = new ClassNode();
            new ClassReader(bytes).accept(cn, 0);
            CurrencyVisualProvider.rewrite(cn);
            ClassWriter cw = new ClassWriter(0);
            cn.accept(cw);
            require(cw.toByteArray().length > 0, "Empty rewritten bytecode for " + target);
            System.out.println("[PASS] CurrencyVisualProvider verify+rewrite: " + target + " (" + cw.toByteArray().length + " bytes)");
        }

        // 2. Verify fail-closed behavior on an unreviewed SHA-256 hash
        boolean failedClosed = false;
        try {
            CurrencyVisualProvider.verify("dev/tysontheember/embersquesting/client/ui/QuestScreen", new byte[32]);
        } catch (IllegalStateException expected) {
            failedClosed = expected.getMessage().contains("requires upstream review");
        }
        require(failedClosed, "CurrencyVisualProvider must fail closed on unreviewed QuestScreen bytes");
        System.out.println("[PASS] CurrencyVisualProvider fail-closed check on unreviewed hash");

        // 3. Verify DailyShopRotationProvider + EmbersRecipeTooltipFixProvider on Ember's Questing 1.11.0
        for (var prov : List.of(new DailyShopRotationProvider(), new EmbersRecipeTooltipFixProvider())) {
            List<ClassProcessor> procs = new ArrayList<>();
            prov.createProcessors(null, procs::add);
            for (ClassProcessor p : procs) {
                int applied = 0;
                for (var entry : classes.entrySet()) {
                    Type t = Type.getObjectType(entry.getKey());
                    if (p.handlesClass(new ClassProcessor.SelectionContext(t, false))) {
                        ClassNode cn = new ClassNode();
                        new ClassReader(entry.getValue()).accept(cn, 0);
                        byte[] digest = sha.digest(entry.getValue());
                        var flags = p.processClass(new ClassProcessor.TransformationContext(t, cn, false, (a, b) -> {}, () -> digest));
                        require(flags == ClassProcessor.ComputeFlags.COMPUTE_FRAMES, "Expected COMPUTE_FRAMES for " + entry.getKey());
                        ClassWriter cw = new ClassWriter(0);
                        cn.accept(cw);
                        applied++;
                        System.out.println("[PASS] " + p.name() + " -> " + entry.getKey() + " (" + cw.toByteArray().length + " bytes)");
                    }
                }
                require(applied == 2, "Expected exactly 2 targets for " + p.name() + ", got " + applied);
            }
        }
        System.out.println("ALL COMPANION 1.0.25 OFFLINE TESTS PASSED!");
    }
}
