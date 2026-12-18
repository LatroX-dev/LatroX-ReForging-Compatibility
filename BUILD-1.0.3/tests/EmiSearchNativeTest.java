import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.zip.*;
import java.io.*;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import org.objectweb.asm.tree.analysis.*;
import org.objectweb.asm.util.*;
import net.latrox.reforging.emisearch.processor.EmiSearchReloadProvider;

public final class EmiSearchNativeTest {
    static int checks;
    static void check(boolean value) { checks++; if (!value) throw new AssertionError("check " + checks); }
    static String methodText(MethodNode method) {
        Textifier printer = new Textifier(); method.accept(new TraceMethodVisitor(printer));
        StringWriter text = new StringWriter(); printer.print(new PrintWriter(text)); return text.toString();
    }
    public static void main(String[] args) throws Exception {
        byte[] raw;
        try (ZipFile zip = new ZipFile(args[0])) { raw=zip.getInputStream(zip.getEntry(EmiSearchReloadProvider.TARGET+".class")).readAllBytes(); }
        EmiSearchReloadProvider.verify(MessageDigest.getInstance("SHA-256").digest(raw)); checks++;
        try { EmiSearchReloadProvider.verify(new byte[32]); throw new AssertionError(); } catch (IllegalStateException expected) { checks++; }
        ClassNode node=new ClassNode(); new ClassReader(raw).accept(node,0);
        Map<String,String> before=new HashMap<>();
        for (MethodNode m:node.methods) before.put(m.name+m.desc,methodText(m));
        int fields=node.fields.size(), methods=node.methods.size();
        EmiSearchReloadProvider.rewrite(node);
        check(node.fields.size()==fields); check(node.methods.size()==methods);
        int patched=0;
        for (MethodNode m:node.methods) {
            new Analyzer<>(new BasicVerifier()).analyze(node.name,m); checks++;
            if (!m.name.equals("run")) check(before.get(m.name+m.desc).equals(methodText(m)));
            for (AbstractInsnNode ins:m.instructions) if (ins instanceof MethodInsnNode call && call.owner.equals(EmiSearchReloadProvider.HELPER)) {
                patched++; check(m.name.equals("run")); check(call.getOpcode()==Opcodes.INVOKESTATIC);
                check(call.desc.equals("(L"+EmiSearchReloadProvider.WIDGET+";)V")); check(call.name.equals("update")); check(!call.itf);
                AbstractInsnNode prev=call.getPrevious(),next=call.getNext();
                while(prev.getOpcode()<0) prev=prev.getPrevious(); while(next.getOpcode()<0) next=next.getNext();
                check(prev instanceof FieldInsnNode f && f.owner.equals("dev/emi/emi/screen/EmiScreenManager") && f.name.equals("search"));
                check(next instanceof MethodInsnNode c && c.owner.equals("dev/emi/emi/screen/EmiScreenManager") && c.name.equals("forceRecalculate"));
                // Restore the one call temporarily: the entire run method must then equal the original.
                call.setOpcode(Opcodes.INVOKEVIRTUAL); call.owner=EmiSearchReloadProvider.WIDGET; call.desc="()V";
                check(before.get(m.name+m.desc).equals(methodText(m)));
                call.setOpcode(Opcodes.INVOKESTATIC); call.owner=EmiSearchReloadProvider.HELPER; call.desc="(L"+EmiSearchReloadProvider.WIDGET+";)V";
            }
        }
        check(patched==1);
        try { EmiSearchReloadProvider.rewrite(node); throw new AssertionError(); } catch(IllegalStateException expected) { checks++; }
        ClassNode foreign=new ClassNode();foreign.name="unrelated/Target";
        try { EmiSearchReloadProvider.rewrite(foreign); throw new AssertionError(); } catch(IllegalArgumentException expected) { checks++; }
        ClassWriter writer=new ClassWriter(0);node.accept(writer);
        ClassNode roundtrip=new ClassNode();new ClassReader(writer.toByteArray()).accept(roundtrip,0);
        for(MethodNode m:roundtrip.methods) {new Analyzer<>(new BasicVerifier()).analyze(roundtrip.name,m);checks++;}
        System.out.println("PASS "+checks+" native checks: exact SHA, one stack-neutral call, every other instruction/handler/method unchanged, completion ordering, verifier and duplicate guard");
    }
}
