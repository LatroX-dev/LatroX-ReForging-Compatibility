package net.latrox.reforging.clientedge;

import java.io.InputStream;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;

/** Narrow integer expansion before frame sizing; exact loader SHA is verified by the provider. */
final class SpriteMipmapPatch implements Opcodes {
    static final String TARGET = "net/minecraft/client/renderer/texture/atlas/SpriteResourceLoader";
    static final String HASH = "35328a5b5ac74dacc6bf240df7368933306f5db4bd80c9d9b1fea314402a6438";
    static final String METHOD = "reforging$expandKnownStaticSprite";
    static final String IMAGE = "com/mojang/blaze3d/platform/NativeImage";
    static final String DESC = "(Ljava/lang/String;L" + IMAGE + ";Ljava/util/Optional;)L" + IMAGE + ";";

    static void rewrite(ClassNode node) {
        if (!TARGET.equals(node.name)) throw new IllegalArgumentException(node.name);
        if (node.methods.stream().anyMatch(m -> m.name.equals(METHOD))) {
            throw new IllegalStateException("Known sprite mipmap patch already applied");
        }
        String loaderDesc = "(Ljava/util/Set;Lnet/minecraft/resources/Identifier;"
                + "Lnet/minecraft/server/packs/resources/Resource;"
                + "Lnet/neoforged/neoforge/client/textures/SpriteContentsConstructor;)"
                + "Lnet/minecraft/client/renderer/texture/SpriteContents;";
        MethodNode loader = node.methods.stream().filter(m -> m.name.equals("lambda$create$0")
                && m.desc.equals(loaderDesc)).findFirst().orElseThrow();
        AbstractInsnNode anchor = null;
        int anchors = 0, reads = 0, frameSizes = 0;
        for (AbstractInsnNode instruction : loader.instructions) {
            if (instruction instanceof MethodInsnNode call) {
                if (call.owner.equals(IMAGE) && call.name.equals("read")
                        && call.desc.equals("(Ljava/io/InputStream;)L" + IMAGE + ";")) {
                    reads++;
                    if (!(call.getNext() instanceof VarInsnNode stored)
                            || stored.getOpcode() != ASTORE || stored.var != 7) {
                        throw new IllegalStateException("Unexpected native image local");
                    }
                }
                if (call.owner.equals("java/util/Optional") && call.name.equals("isPresent")) {
                    if (!(call.getPrevious() instanceof VarInsnNode optional)
                            || optional.getOpcode() != ALOAD || optional.var != 4) {
                        throw new IllegalStateException("Unexpected native animation local");
                    }
                    anchors++;
                    anchor = call.getPrevious();
                }
                if (call.name.equals("calculateFrameSize")) frameSizes++;
            }
        }
        if (reads != 1 || anchors != 1 || frameSizes != 1 || loader.maxLocals != 11) {
            throw new IllegalStateException("Unexpected native sprite loader structure");
        }
        MethodNode injected;
        try (InputStream in = SpriteMipmapPatch.class.getResourceAsStream(
                "/net/latrox/reforging/clientedge/SpriteMipmapTemplate.class")) {
            if (in == null) throw new IllegalStateException("Missing sprite expansion template");
            ClassNode template = new ClassNode();
            new ClassReader(in).accept(template, 0);
            injected = template.methods.stream().filter(m -> m.name.equals("adjust")
                    && m.desc.equals(DESC)).findFirst().orElseThrow();
        } catch (java.io.IOException failure) {
            throw new IllegalStateException(failure);
        }
        injected.name = METHOD;
        injected.access = ACC_PRIVATE | ACC_STATIC | ACC_SYNTHETIC;
        node.methods.add(injected);
        InsnList code = new InsnList();
        code.add(new VarInsnNode(ALOAD, 1));
        code.add(new MethodInsnNode(INVOKEVIRTUAL, "net/minecraft/resources/Identifier", "toString", "()Ljava/lang/String;", false));
        code.add(new VarInsnNode(ALOAD, 7));
        code.add(new VarInsnNode(ALOAD, 4));
        code.add(new MethodInsnNode(INVOKESTATIC, TARGET, METHOD, DESC, true));
        code.add(new VarInsnNode(ASTORE, 7));
        // The anchor follows stream cleanup and precedes both animated and static frame sizing.
        loader.instructions.insertBefore(anchor, code);
    }
}
