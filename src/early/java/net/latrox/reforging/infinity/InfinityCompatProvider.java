package net.latrox.reforging.infinity;

import java.util.HexFormat;
import java.util.Set;
import net.neoforged.neoforgespi.transformation.*;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;

/** Pack-owned, narrow initialization repair. No original classes/assets are bundled. */
public final class InfinityCompatProvider implements ClassProcessorProvider {
    @Override public void createProcessors(Context context, Collector collector) {
        collector.add(new AsgreonProcessor());
        collector.add(new StructureDirectoryProcessor());
    }
    public static final class AsgreonProcessor implements ClassProcessor, Opcodes {
        public static final String TARGET="com/Infinity/Nexus/Mod/entity/custom/Asgreon";
        public static final String EXPECTED_SHA256="969c51bc202fc6ef5693e20663d58ace11b379971ae316601dc8fb3ff97e2bad";
        private static final String DATA="net/minecraft/network/syncher/SynchedEntityData";
        private static final String BUILDER=DATA+"$Builder";
        private static final String ACCESSOR="Lnet/minecraft/network/syncher/EntityDataAccessor;";
        private static final String SET="("+ACCESSOR+"Ljava/lang/Object;)V";
        private static final String DEFINE="("+ACCESSOR+"Ljava/lang/Object;)L"+BUILDER+";";
        @Override public ProcessorName name(){return new ProcessorName("reforging","infinity_asgreon_initialization");}
        @Override public Set<ProcessorName> runsBefore(){return Set.of(ClassProcessorIds.MIXIN);}
        @Override public boolean handlesClass(SelectionContext c){return !c.empty()&&TARGET.equals(c.type().getInternalName());}
        @Override public ComputeFlags processClass(TransformationContext c){
            String hash=HexFormat.of().formatHex(c.initialSha256());
            if(!EXPECTED_SHA256.equals(hash))throw new IllegalStateException("ReForging Infinity Asgreon fix encountered unreviewed upstream class "+hash+"; review this compatibility library after updating Infinity Nexus.");
            rewrite(c.node());
            c.audit("Repaired four Asgreon synchronized data definitions before entityData is initialized");
            org.slf4j.LoggerFactory.getLogger("ReForgingInfinityCompat").info("[REFORGING] Corrected four Infinity Nexus Asgreon synchronized data definitions; original JAR unchanged.");
            return ComputeFlags.COMPUTE_MAXS;
        }
        public static void rewrite(ClassNode node){
            if(!TARGET.equals(node.name))throw new IllegalArgumentException("Unexpected class "+node.name);
            MethodNode target=null;
            for(MethodNode m:node.methods)if(m.name.equals("defineSynchedData")&&m.desc.equals("(L"+BUILDER+";)V")){
                if(target!=null)throw new IllegalStateException("Duplicate Asgreon initializer");target=m;
            }
            if(target==null)throw new IllegalStateException("Missing Asgreon initializer");
            int receivers=0,calls=0;
            for(AbstractInsnNode n:target.instructions.toArray()){
                if(n instanceof FieldInsnNode f&&f.getOpcode()==GETFIELD&&f.name.equals("entityData")){
                    if(!f.desc.equals("L"+DATA+";"))throw new IllegalStateException("Unexpected entityData type");
                    if(!(n.getPrevious() instanceof VarInsnNode v&&v.getOpcode()==ALOAD&&v.var==0))throw new IllegalStateException("Unexpected entityData receiver");
                    ((VarInsnNode)n.getPrevious()).var=1;
                    target.instructions.remove(n);receivers++;
                }
                if(n instanceof MethodInsnNode call&&call.owner.equals(DATA)&&call.name.equals("set")){
                    if(!call.desc.equals(SET)||call.getOpcode()!=INVOKEVIRTUAL)throw new IllegalStateException("Unexpected entityData.set signature");
                    call.owner=BUILDER;call.name="define";call.desc=DEFINE;
                    target.instructions.insert(call,new InsnNode(POP));calls++;
                }
            }
            if(receivers!=4||calls!=4)throw new IllegalStateException("Expected four Asgreon initialization fixes, saw "+receivers+" receivers and "+calls+" calls");
        }
    }
}
