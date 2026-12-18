package net.latrox.reforging.wildcreatures;
import java.util.*;
import net.neoforged.neoforgespi.transformation.*;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;

/** One exact upstream category error; no config, weight, biome or entity change. */
public final class CrabSpawnProvider implements ClassProcessorProvider {
    public static final String TARGET="com/mki/wildcreatures/registry/SpawnDefinitions";
    public static final String HASH="81fedb00faf171fd1a399ae4a5c17bb48a9eed53c93d5e22bc4aab75d2e67c72";
    public void createProcessors(Context c,Collector collector){collector.add(new Processor());}
    public static final class Processor implements ClassProcessor {
        public ProcessorName name(){return new ProcessorName("reforging","wildcreatures_crab_spawn_category");}
        public Set<ProcessorName> runsBefore(){return Set.of(ClassProcessorIds.MIXIN);}
        public boolean handlesClass(SelectionContext c){return !c.empty()&&TARGET.equals(c.type().getInternalName());}
        public ComputeFlags processClass(TransformationContext c){
            if(!HASH.equals(HexFormat.of().formatHex(c.initialSha256())))throw new IllegalStateException("WildCreatures SpawnDefinitions changed; review the version-specific ReForging companion");
            rewrite(c.node());c.audit("Corrected only Crab ocean category WATER_CREATURE to registered CREATURE");
            org.slf4j.LoggerFactory.getLogger("ReForgingWildCreatures").info("[REFORGING] Corrected WildCreatures Crab ocean spawn category; weights, groups, biomes and original JAR unchanged");
            return ComputeFlags.SIMPLE_REWRITE;
        }
    }
    public static void rewrite(ClassNode node){
        if(!TARGET.equals(node.name))throw new IllegalStateException("Unexpected target "+node.name);
        int changes=0;
        for(var method:node.methods)if(method.name.equals("build")&&method.desc.equals("()Ljava/util/List;"))
            for(var instruction:method.instructions)if(instruction instanceof FieldInsnNode f&&f.getOpcode()==Opcodes.GETSTATIC&&f.owner.equals("net/minecraft/world/entity/MobCategory")&&f.name.equals("WATER_CREATURE")){
                var next=f.getNext();while(next!=null&&next.getOpcode()<0)next=next.getNext();
                if(next instanceof FieldInsnNode entity&&entity.getOpcode()==Opcodes.GETSTATIC&&entity.owner.equals("com/mki/wildcreatures/registry/ModEntityTypes")&&entity.name.equals("CRAB")){f.name="CREATURE";changes++;}
            }
        if(changes!=1)throw new IllegalStateException("Expected exactly one Crab ocean category change, got "+changes);
    }
}
