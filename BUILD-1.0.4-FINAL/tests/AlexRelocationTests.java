import java.nio.file.Path;
import java.util.Arrays;
import java.util.zip.ZipFile;
import net.latrox.reforging.reload.client.AlexReloadMixinPlugin;
import org.objectweb.asm.*;
import org.objectweb.asm.commons.*;

/** Whole-class comparison after precisely normalizing the upstream namespace relocation. */
public final class AlexRelocationTests {
    public static void main(String[] args) throws Exception {
        String oldName = AlexReloadMixinPlugin.TARGET;
        String newName = AlexReloadMixinPlugin.RELOCATED_TARGET;
        byte[] oldClass = read(args[0], oldName), newClass = read(args[1], newName);
        AlexReloadMixinPlugin.verifyOriginal(oldName, oldClass);
        AlexReloadMixinPlugin.verifyOriginal(newName, newClass);
        if (!Arrays.equals(normalize(oldClass), normalize(newClass)))
            throw new AssertionError("Alex 1.3.2 changed behavior beyond the reviewed namespace relocation");
        byte[] drift = newClass.clone(); drift[drift.length - 1] ^= 1;
        try { AlexReloadMixinPlugin.verifyOriginal(newName, drift); throw new AssertionError("Accepted unknown bytes"); }
        catch (IllegalStateException expected) { }
        try { AlexReloadMixinPlugin.verifyOriginal(oldName, newClass); throw new AssertionError("Accepted wrong namespace/hash pair"); }
        catch (IllegalStateException expected) { }
        try { AlexReloadMixinPlugin.verifyOriginal("unknown.Target", newClass); throw new AssertionError("Accepted unknown target"); }
        catch (IllegalStateException expected) { }
        System.out.println("ALEX_RELOCATION_TESTS_OK checks=6 normalizedWholeClassEqual=true");
    }
    private static byte[] read(String jar, String target) throws Exception {
        try (ZipFile zip = new ZipFile(Path.of(jar).toFile())) {
            return zip.getInputStream(zip.getEntry(target.replace('.', '/') + ".class")).readAllBytes();
        }
    }
    private static byte[] normalize(byte[] data) {
        ClassWriter writer = new ClassWriter(0);
        new ClassReader(data).accept(new ClassRemapper(writer, new Remapper(Opcodes.ASM9) {
            @Override public String map(String name) {
                return name.replace("com/github/alexthe668/", "com/github/alexthe666/");
            }
        }), 0);
        return writer.toByteArray();
    }
}
