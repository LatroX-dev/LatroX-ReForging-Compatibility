package net.latrox.reforging.bakeries.processor;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;

import java.io.*;

/** Exact-version offline transformations. Fail closed when injection counts change. */
public class MachineEdits implements Opcodes {
    static final String P="com/renyigesai/bakeries/common/", S="Lnet/minecraft/world/item/ItemStack;";
    static final String H="net/latrox/reforging/bakeries/MachineQualityCompat";
    static final String R="Lnet/minecraft/world/item/crafting/RecipeInput;";
    static final String I="net/neoforged/neoforge/items/ItemStackHandler";
    static final String L="Lnet/minecraft/world/level/Level;", B="Lnet/minecraft/core/BlockPos;", Q="Lde/cadentem/quality_food/core/codecs/Quality;";
    static int changes;
    static InsnList list(AbstractInsnNode... nodes) { InsnList l=new InsnList(); for(var n:nodes)l.add(n); return l; }
    static VarInsnNode a(int slot){return new VarInsnNode(ALOAD,slot);}
    static MethodInsnNode helper(String name,String desc){return new MethodInsnNode(INVOKESTATIC,H,name,desc,false);}
    static boolean call(AbstractInsnNode n,String owner,String name){return n instanceof MethodInsnNode m && m.owner.equals(owner)&&m.name.equals(name);}
    static void require(int actual,int expected,String what){if(actual!=expected)throw new IllegalStateException(what+": "+actual+" != "+expected);changes+=actual;}
    static int transform(String name,ClassNode c){
        int edits=0;
        if(name.equals(P+"recipe/DoughCraftingTableRecipe.class")) {
            String d="(Lnet/minecraft/world/item/crafting/SingleRecipeInput;)"+S;
            if(c.methods.stream().anyMatch(m->m.name.equals("assemble")&&m.desc.equals(d)))throw new IllegalStateException("Unexpected override");
            MethodNode m=new MethodNode(ACC_PUBLIC,"assemble",d,null,null);
            m.instructions.add(list(a(0),a(1),new MethodInsnNode(INVOKESPECIAL,c.superName,"assemble",d,false),a(1),helper("fromInput","("+S+R+")"+S),new InsnNode(ARETURN)));
            c.methods.add(m);edits++;
        }
        for(MethodNode m:c.methods){
            if((name.equals(P+"blocks/moka_pot/MokaPotBlock.class") && m.name.equals("useItemOn")) || (name.equals(P+"blocks/tank/YeastTankBlock.class") && m.name.equals("ladleOut"))) {
                int q=m.maxLocals++;boolean moka=name.contains("moka_pot");
                m.instructions.insert(list(a(moka?3:0),a(moka?4:1),helper("capture","("+L+B+")"+Q),new VarInsnNode(ASTORE,q)));
                for(AbstractInsnNode n:m.instructions.toArray())if(call(n,"net/minecraft/world/item/ItemStack","<init>")) {m.instructions.insert(n,list(a(q),helper("apply","("+S+Q+")"+S)));edits++;}
            }
            if(name.equals(P+"blocks/tank/FermentationTankBlock.class") && m.name.equals("fillFlour")) {
                m.instructions.insert(list(a(0),a(1),a(2),a(3),a(4),helper("rememberFlour","("+L+B+"Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/InteractionHand;)V")));edits++;
            }
            if(name.equals(P+"blocks/blander/BlenderBlockEntity.class") && m.name.equals("canCraft")) {
                m.instructions.clear();m.tryCatchBlocks.clear(); if(m.localVariables!=null)m.localVariables.clear();
                m.instructions.add(list(a(1),a(2),helper("canMerge","("+S+S+")Z"),new InsnNode(IRETURN)));edits++;
            }
            for(AbstractInsnNode n:m.instructions.toArray()) {
                if(name.equals(P+"blocks/moka_pot/MokaPotBlockEntity.class") && m.name.equals("tick") && call(n,I,"extractItem")) {
                    m.instructions.insert(n,list(a(0),helper("brewed","("+S+"Lnet/minecraft/world/level/block/entity/BlockEntity;)"+S)));edits++;
                }
                if(name.equals(P+"blocks/tank/FermentationTankBlock.class") && m.name.equals("randomTick") && call(n,"net/minecraft/server/level/ServerLevel","setBlock")) {
                    m.instructions.set(n,helper("replaceKeepingQuality","("+L+B+"Lnet/minecraft/world/level/block/state/BlockState;I)Z"));edits++;
                }
                if(name.equals(P+"blocks/blander/BlenderBlockEntity.class") && m.name.equals("craftItem") && call(n,"net/minecraft/world/item/ItemStackTemplate","create") && call(n.getPrevious(),P+"recipe/blender/BlenderRecipe","result")) {
                    // The blender is a Container. Slots 0 through 8 are ingredients, 9 and 10 hold the container and result.
                    m.instructions.insert(n, list(a(0), new IntInsnNode(BIPUSH, 9),
                            helper("fromContainer", "(" + S + "Lnet/minecraft/world/Container;I)" + S)));
                    edits++;
                }
                if(name.equals(P+"blocks/oven/OvenBlockEntity.class") && m.name.equals("craftItem") && call(n,I,"setStackInSlot")) {
                    // Existing stack is [handler, slot, output]; append original ingredient.
                    m.instructions.insertBefore(n,list(a(0),new VarInsnNode(ILOAD,2),new MethodInsnNode(INVOKEVIRTUAL,c.name,"getItem","(I)"+S,false),helper("transfer","("+S+S+")"+S)));edits++;
                }
                if(name.equals(P+"items/BreadKnifeItem.class") && m.name.equals("use") && call(n,P+"recipe/BreadKnifeRecipe","getAllResults")) {
                    m.instructions.insert(n,list(a(9),new MethodInsnNode(INVOKEVIRTUAL,"net/minecraft/world/entity/item/ItemEntity","getItem","()"+S,false),helper("knifeOutputs","(Lnet/minecraft/core/NonNullList;"+S+")Lnet/minecraft/core/NonNullList;")));edits++;
                }
                if(name.equals(P+"blocks/toaster/ToasterBlockEntity.class") && m.name.equals("cookTick") && call(n,"net/minecraft/world/item/crafting/CampfireCookingRecipe","assemble")) {
                    m.instructions.insert(n,list(a(6),helper("transfer","("+S+S+")"+S)));edits++;
                }
                if(Set.of(P+"recipe/MultiOutputSingleItemRecipe.class",P+"recipe/OvenRecipe.class",P+"recipe/blender/BlenderRecipe.class",P+"recipe/drink/DrinkRecipe.class").contains(name)
                    && m.name.equals("assemble") && !m.desc.equals("("+R+")"+S) && n.getOpcode()==ARETURN) {
                    m.instructions.insertBefore(n,list(a(1),helper("fromInput","("+S+R+")"+S)));edits++;
                }
            }
        }
        int expected=(name.equals(P+"blocks/blander/BlenderBlockEntity.class") || name.equals(P+"blocks/tank/FermentationTankBlock.class"))?2:1;
        require(edits,expected,name);
        return edits;
    }
}
