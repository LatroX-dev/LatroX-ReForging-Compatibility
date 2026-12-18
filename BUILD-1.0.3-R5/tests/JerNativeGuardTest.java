import java.nio.file.*;
import java.util.*;
import java.security.*;
import java.util.zip.*;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import net.latrox.reforging.viewertransform.ViewerCompatProvider;

public final class JerNativeGuardTest {
 static int checks;
 static void check(boolean value,String label){if(!value)throw new AssertionError(label);checks++;}
 public static void main(String[] args)throws Exception {
  try(var z=new ZipFile(args[0])) {
   for(String name:List.of("jeresources/util/VillagersHelper","jeresources/collection/TradeList")) {
    byte[] bytes=z.getInputStream(z.getEntry(name+".class")).readAllBytes();
    check(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)).equals(ViewerCompatProvider.HASHES.get(name)),"Current original class passes unchanged production SHA guard: "+name);
    var node=new ClassNode();new ClassReader(bytes).accept(node,0);
    ViewerCompatProvider.rewrite(node);
    int calls=0;for(var m:node.methods)for(var ins:m.instructions)if(ins instanceof MethodInsnNode n && n.owner.startsWith("net/latrox/reforging/viewer/"))calls++;
    check(calls==(name.endsWith("VillagersHelper")?1:2),"Exact intended runtime bridge calls: "+name);
    var writer=new ClassWriter(ClassWriter.COMPUTE_MAXS);node.accept(writer);byte[] transformed=writer.toByteArray();
    check(!Arrays.equals(bytes,transformed),"Native target transformed");
    check(new ClassReader(transformed).getClassName().equals(name),"Valid native transformed class");
   }
  }
  System.out.println("PASS "+checks+" current JER original SHA and native transform checks");
 }
}
