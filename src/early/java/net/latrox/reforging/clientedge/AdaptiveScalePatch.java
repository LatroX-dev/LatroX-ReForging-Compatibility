package net.latrox.reforging.clientedge;

import java.io.InputStream;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;

/** Only Auto=0 gains enough logical space for mod dialogs; manual scales remain vanilla. */
final class AdaptiveScalePatch implements Opcodes {
    static final String TARGET="com/mojang/blaze3d/platform/Window";
    static final String HASH="b3bf47e8b5b855d7a8b77aff77da27b46a928c6cdfa00bec1ffe9f9e8baadf94";
    static final String METHOD="reforging$adaptiveAutoScale";
    static void rewrite(ClassNode node) {
        if (!TARGET.equals(node.name)) throw new IllegalArgumentException(node.name);
        MethodNode original=node.methods.stream().filter(m -> m.name.equals("calculateScale") && m.desc.equals("(IZ)I")).findFirst().orElseThrow();
        if (node.methods.stream().anyMatch(m -> m.name.equals(METHOD))) throw new IllegalStateException("Auto-scale patch already applied");
        int returns=0, width=0, height=0;
        AbstractInsnNode exit=null;
        for (AbstractInsnNode n:original.instructions) {
            if (n.getOpcode()==IRETURN) {returns++;exit=n;}
            if (n instanceof FieldInsnNode f && f.owner.equals(TARGET) && f.desc.equals("I")) {
                if (f.name.equals("framebufferWidth")) width++;
                if (f.name.equals("framebufferHeight")) height++;
            }
        }
        if (returns!=1 || width!=2 || height!=2 || original.maxLocals!=4) throw new IllegalStateException("Unexpected native scale method");
        MethodNode template;
        try(InputStream in=AdaptiveScalePatch.class.getResourceAsStream("/net/latrox/reforging/clientedge/AdaptiveScaleTemplate.class")) {
            if (in==null) throw new IllegalStateException("Missing own adaptive method template");
            ClassNode source=new ClassNode(); new ClassReader(in).accept(source,0);
            template=source.methods.stream().filter(m -> m.name.equals("adjust") && m.desc.equals("(IIIIZ)I")).findFirst().orElseThrow();
        } catch (java.io.IOException e) {throw new IllegalStateException(e);}
        template.name=METHOD;
        template.access=ACC_PRIVATE|ACC_STATIC|ACC_SYNTHETIC;
        node.methods.add(template);
        InsnList code=new InsnList();
        // The unmodified native method has already selected its normal result.
        // Consume that value together with framebuffer dimensions and the original options.
        code.add(new VarInsnNode(ALOAD,0));code.add(new FieldInsnNode(GETFIELD,TARGET,"framebufferWidth","I"));
        code.add(new VarInsnNode(ALOAD,0));code.add(new FieldInsnNode(GETFIELD,TARGET,"framebufferHeight","I"));
        code.add(new VarInsnNode(ILOAD,1));code.add(new VarInsnNode(ILOAD,2));
        code.add(new MethodInsnNode(INVOKESTATIC,TARGET,METHOD,"(IIIIZ)I",false));
        original.instructions.insertBefore(exit,code);
    }
}
