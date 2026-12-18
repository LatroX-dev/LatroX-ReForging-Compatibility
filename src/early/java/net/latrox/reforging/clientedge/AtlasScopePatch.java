package net.latrox.reforging.clientedge;

import java.io.InputStream;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;

final class AtlasScopePatch implements Opcodes {
    static final String TARGET = "net/minecraft/client/renderer/texture/atlas/SpriteSourceList";
    static final String HASH = "8256e5a3abe5ec4c044ae90d48f355fed705551ffa6b0de97a68d9910332ef7c";
    static final String METHOD = "reforging$scopeKnownAtlasDirectory";
    static final String DESC = "(Lcom/google/gson/JsonElement;Ljava/lang/String;Ljava/lang/String;)Lcom/google/gson/JsonElement;";
    static void rewrite(ClassNode node) {
        if (!TARGET.equals(node.name)) throw new IllegalArgumentException(node.name);
        if (node.methods.stream().anyMatch(m -> m.name.equals(METHOD))) throw new IllegalStateException("Atlas scope patch already applied");
        MethodNode load = node.methods.stream().filter(m -> m.name.equals("load") && m.desc.equals(
                "(Lnet/minecraft/server/packs/resources/ResourceManager;Lnet/minecraft/resources/Identifier;)L" + TARGET + ";")).findFirst().orElseThrow();
        MethodInsnNode parse = null;
        int count = 0;
        for (AbstractInsnNode instruction : load.instructions) {
            if (instruction instanceof MethodInsnNode call && call.owner.equals("net/minecraft/util/StrictJsonParser")
                    && call.name.equals("parse") && call.desc.equals("(Ljava/io/Reader;)Lcom/google/gson/JsonElement;")) {
                parse = call;
                count++;
            }
        }
        if (count != 1 || load.maxLocals != 9) throw new IllegalStateException("Unexpected atlas definition loader structure");
        MethodNode injected;
        try (InputStream in = AtlasScopePatch.class.getResourceAsStream("/net/latrox/reforging/clientedge/AtlasScopeTemplate.class")) {
            if (in == null) throw new IllegalStateException("Missing atlas scope template");
            ClassNode template = new ClassNode(); new ClassReader(in).accept(template, 0);
            injected = template.methods.stream().filter(m -> m.name.equals("adjust") && m.desc.equals(DESC)).findFirst().orElseThrow();
        } catch (java.io.IOException failure) { throw new IllegalStateException(failure); }
        injected.name = METHOD;
        injected.access = ACC_PRIVATE | ACC_STATIC | ACC_SYNTHETIC;
        node.methods.add(injected);
        InsnList code = new InsnList();
        code.add(new VarInsnNode(ALOAD, 5));
        code.add(new MethodInsnNode(INVOKEVIRTUAL, "net/minecraft/server/packs/resources/Resource", "sourcePackId", "()Ljava/lang/String;", false));
        code.add(new VarInsnNode(ALOAD, 1));
        code.add(new MethodInsnNode(INVOKEVIRTUAL, "net/minecraft/resources/Identifier", "toString", "()Ljava/lang/String;", false));
        code.add(new MethodInsnNode(INVOKESTATIC, TARGET, METHOD, DESC, false));
        load.instructions.insert(parse, code);
    }
}
