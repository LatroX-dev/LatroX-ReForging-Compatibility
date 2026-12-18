package net.latrox.reforging.emcfireworks;

import java.util.HexFormat;
import java.util.Set;
import net.neoforged.neoforgespi.transformation.*;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;

/** Only the additional components of one three-output vanilla rocket batch are apportioned. */
public final class FireworksEmcProvider implements ClassProcessorProvider, Opcodes {
    public static final String TARGET="com/yaskulsky/equivox/emc/components/processor/FireworkProcessor";
    public static final String SHA256="26811be74d00d834a157020d19850d77c0abd056b8b602186c903e4a8102bd4f";
    public static final String METHOD="(Lcom/yaskulsky/equivox/api/ItemInfo;JLnet/minecraft/world/item/component/Fireworks;)J";
    public void createProcessors(Context context, Collector collector) { collector.add(new Processor()); }
    public static final class Processor implements ClassProcessor {
        public ProcessorName name() { return new ProcessorName("reforging","fireworks_emc"); }
        public Set<ProcessorName> runsBefore() { return Set.of(ClassProcessorIds.MIXIN); }
        public boolean handlesClass(SelectionContext context) { return !context.empty() && TARGET.equals(context.type().getInternalName()); }
        public ComputeFlags processClass(TransformationContext context) {
            if (!SHA256.equals(HexFormat.of().formatHex(context.initialSha256())))
                throw new IllegalStateException("ReForging firework EMC requires review after an Equivox update: " + context.node().name);
            rewrite(context.node());
            context.audit("Apportioned additional rocket component EMC over the native three-output batch; original JAR unchanged");
            org.slf4j.LoggerFactory.getLogger("ReForgingFireworksEMC").info("[REFORGING] Applied separate firework-component batch EMC repair");
            return ComputeFlags.COMPUTE_FRAMES;
        }
    }
    public static void rewrite(ClassNode type) {
        if (!TARGET.equals(type.name)) throw new IllegalArgumentException("Unrelated class");
        MethodNode method=type.methods.stream().filter(m->m.name.equals("recalculateEMC") && m.desc.equals(METHOD)).findFirst().orElseThrow();
        AbstractInsnNode successful=null; int zeros=0, successes=0;
        for (AbstractInsnNode node:method.instructions) if (node.getOpcode()==LRETURN) {
            AbstractInsnNode previous=node.getPrevious(); while(previous!=null && previous.getOpcode()<0) previous=previous.getPrevious();
            if(previous!=null && previous.getOpcode()==LCONST_0) zeros++;
            else if(previous instanceof VarInsnNode load && load.getOpcode()==LLOAD && load.var==2) {successful=node; successes++;}
            else throw new IllegalStateException("Unexpected firework return shape");
        }
        if(zeros!=2 || successes!=1 || method.maxLocals!=10) throw new IllegalStateException("Unexpected native firework processor layout");
        int base=method.maxLocals; method.maxLocals+=2;
        InsnList save=new InsnList(); save.add(new VarInsnNode(LLOAD,2)); save.add(new VarInsnNode(LSTORE,base)); method.instructions.insert(save);
        // The original successful total is already on the stack. Early zero returns and
        // original exact-arithmetic exceptions bypass this code unchanged.
        InsnList divide=new InsnList();
        divide.add(new VarInsnNode(LLOAD,base));
        divide.add(new MethodInsnNode(INVOKESTATIC,"java/lang/Math","subtractExact","(JJ)J",false));
        divide.add(new LdcInsnNode(3L)); divide.add(new InsnNode(LDIV));
        divide.add(new VarInsnNode(LLOAD,base));
        divide.add(new MethodInsnNode(INVOKESTATIC,"java/lang/Math","addExact","(JJ)J",false));
        method.instructions.insertBefore(successful,divide);
    }
}
