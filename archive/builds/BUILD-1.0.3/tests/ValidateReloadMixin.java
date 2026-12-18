import java.nio.file.*;
import java.util.*;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import org.spongepowered.asm.launch.MixinBootstrap;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.service.MixinService;
import net.latrox.reforging.reload.client.AlexReloadMixinPlugin;

public final class ValidateReloadMixin {
    public static void main(String[] args) throws Exception {
        String name = AlexReloadMixinPlugin.TARGET;
        byte[] original;
        try (var in = ValidateReloadMixin.class.getClassLoader().getResourceAsStream(name.replace('.', '/') + ".class")) {
            original = in.readAllBytes();
        }
        AlexReloadMixinPlugin.verifyOriginal(original);
        byte[] changed = original.clone(); changed[changed.length - 1] ^= 1;
        try { AlexReloadMixinPlugin.verifyOriginal(changed); throw new AssertionError("Changed native target accepted"); }
        catch (IllegalStateException expected) { if (!expected.getMessage().contains("Native class changed")) throw expected; }
        boolean client = args[0].equals("CLIENT");
        System.setProperty("mixin.debug.countInjections", "true");
        MixinBootstrap.init();
        MixinEnvironment.getDefaultEnvironment().setSide(client ? MixinEnvironment.Side.CLIENT : MixinEnvironment.Side.SERVER);
        Mixins.addConfiguration("reforging_reload_minimap.mixins.json");
        var service = (NativeMixinService)MixinService.getService();
        var transformer = service.factory().createTransformer();
        MixinEnvironment.getDefaultEnvironment().setActiveTransformer(transformer);
        byte[] after = transformer.transformClassBytes(name, name, original);
        if (client) {
            if (Arrays.equals(original, after)) throw new AssertionError("Client target unchanged");
            var node = new ClassNode(); new ClassReader(after).accept(node, 0);
            var hooks = node.methods.stream().filter(m -> m.name.contains("reforging$sampleLiveSprite")
                    && m.desc.contains("CallbackInfoReturnable;")).toList();
            if (hooks.size() != 1) throw new AssertionError("Expected exactly one injected handler " + hooks);
            var target = node.methods.stream().filter(m -> m.name.equals("getBlockColor")).findFirst().orElseThrow();
            boolean invokes = false;
            for (var insn : target.instructions) if (insn instanceof MethodInsnNode call && call.name.equals(hooks.getFirst().name)) invokes = true;
            if (!invokes) throw new AssertionError("getBlockColor does not invoke new handler");
            // Mixin must remap lambda handles away from the mixin class as well.
            int liveLookups = 0;
            for (var method : node.methods) for (var insn : method.instructions) {
                if (insn instanceof MethodInsnNode call) {
                    if (call.owner.equals("net/minecraft/client/resources/model/sprite/AtlasManager")
                            && call.name.equals("getAtlasOrThrow")) throw new AssertionError("Texture/logical atlas-ID API regression");
                    if (call.owner.equals("net/latrox/reforging/reload/client/LiveSpriteLookup")
                            && call.name.equals("resolve")) liveLookups++;
                }
                if (insn instanceof InvokeDynamicInsnNode indy) for (Object arg : indy.bsmArgs)
                    if (arg instanceof Handle handle && handle.getOwner().contains("/mixin/AlexOctopusColorReloadMixin"))
                        throw new AssertionError("Unremapped lambda " + handle);
            }
            if (liveLookups != 1) throw new AssertionError("Expected exactly one texture-ID-safe live sprite lookup");
            Files.write(Path.of(args[1], "OctopusColorRegistry.transformed.class"), after);
        } else if (!Arrays.equals(original, after)) throw new AssertionError("Server applied a client mixin");
        System.out.println("PASS " + args[0] + " native Mixin transform; exact original target verified; changed target rejected");
    }
}
