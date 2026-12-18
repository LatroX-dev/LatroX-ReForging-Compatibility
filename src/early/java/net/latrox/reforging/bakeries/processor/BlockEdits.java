package net.latrox.reforging.bakeries.processor;
import java.nio.file.*;
import java.io.*;
import java.util.*;
import java.util.jar.*;
import java.util.zip.*;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;


/** Exact bytecode sites from Bakeries 1.0.0. Fail closed if an upstream method changes. */
public final class BlockEdits implements Opcodes {
    static final String BASE="com/renyigesai/bakeries/";
    static final String H="net/latrox/reforging/bakeries/BlockQualityCompat";
    static final String L="Lnet/minecraft/world/level/Level;", P="Lnet/minecraft/core/BlockPos;";
    static final String S="Lnet/minecraft/world/item/ItemStack;", Q="Lde/cadentem/quality_food/core/codecs/Quality;";
    static final String R="Lnet/minecraft/world/InteractionResult;";
    static int changes=0;
    static MethodInsnNode call(String name,String desc){return new MethodInsnNode(INVOKESTATIC,H,name,desc,false);}
    static void load(InsnList i,int... args){for(int a:args)i.add(new VarInsnNode(ALOAD,a));}
    static void require(boolean value,String text){if(!value)throw new IllegalStateException(text);}
    static void quality(MethodNode m,int level,int pos) {
        int q=m.maxLocals++;
        InsnList head=new InsnList();load(head,level,pos);head.add(call("capture","("+L+P+")"+Q));head.add(new VarInsnNode(ASTORE,q));
        m.instructions.insert(head);
        int count=0;
        for(var n:m.instructions.toArray())if(n instanceof MethodInsnNode x && x.owner.equals("net/minecraft/world/item/ItemStack")&&x.name.equals("<init>")){
            InsnList apply=new InsnList();load(apply,q);apply.add(call("apply","("+S+Q+")"+S));m.instructions.insert(n,apply);count++;
        }
        require(count==1,"Expected one stack constructor in "+m.name+m.desc+", got "+count);changes++;
    }
    static void replace(MethodNode m,String helper,boolean receiver){
        String desc=receiver?"(L"+BASE+"api/items/PileItem;"+m.desc.substring(1):m.desc;
        m.instructions.clear();m.tryCatchBlocks.clear();if(m.localVariables!=null)m.localVariables.clear();
        InsnList i=m.instructions;int slot=0;if(receiver)load(i,0);slot=1;
        for(Type t:Type.getArgumentTypes(m.desc)){i.add(new VarInsnNode(t.getOpcode(ILOAD),slot));slot+=t.getSize();}
        i.add(call(helper,desc));i.add(new InsnNode(ARETURN));m.maxLocals=slot;changes++;
    }
    static void conditionalPile(MethodNode m){
        InsnList i=new InsnList();load(i,0,1,2,3,4,5,6);
        i.add(call("mixedQualityPile","(L"+BASE+"api/items/PileItem;"+m.desc.substring(1)));
        i.add(new InsnNode(DUP));LabelNode proceed=new LabelNode();i.add(new JumpInsnNode(IFNULL,proceed));i.add(new InsnNode(ARETURN));i.add(proceed);i.add(new InsnNode(POP));
        m.instructions.insert(i);changes++;
    }
    static void wholeGuard(MethodNode m){
        InsnList i=new InsnList();load(i,2,3,4,1);i.add(call("rejectDifferentWholeFood","(Lnet/minecraft/world/level/block/state/BlockState;"+L+P+S+")Z"));
        LabelNode proceed=new LabelNode();i.add(new JumpInsnNode(IFEQ,proceed));i.add(new FieldInsnNode(GETSTATIC,"net/minecraft/world/InteractionResult","PASS","Lnet/minecraft/world/InteractionResult$Pass;"));i.add(new InsnNode(ARETURN));i.add(proceed);m.instructions.insert(i);changes++;
    }
    static int patch(String path,ClassNode c){
        int before=changes;
        for(MethodNode m:c.methods){
            if(c.name.equals(BASE+"api/blocks/AKnifeCutBlock")&&m.name.equals("cut"))quality(m,1,3);
            if(c.name.equals(BASE+"api/blocks/AbstractPileBlock")&&m.name.equals("take"))quality(m,2,3);
            if(c.name.equals(BASE+"common/blocks/MouldToastBlock")&&m.name.equals("take"))quality(m,1,2);
            if(c.name.equals(BASE+"api/items/PileItem")){
                if(m.name.equals("addMixBlock"))replace(m,"appendMix",false);
                if(m.name.equals("placeMixBlock"))replace(m,"convertMix",true);
                if(m.name.equals("addPileBlock"))conditionalPile(m);
            }
            if(List.of(BASE+"common/blocks/CountryBreadBlock",BASE+"common/blocks/ToastBlock",BASE+"common/blocks/MouldToastBlock").contains(c.name)&&m.name.equals("useItemOn"))wholeGuard(m);
            if(c.name.equals(BASE+"common/blocks/glass_drink_cup/GlassDrinkCupBlock")&&m.name.equals("spawnOrSetBlock")){
                int n=0;for(var ins:m.instructions.toArray())if(ins instanceof MethodInsnNode x&&x.owner.equals("net/minecraft/world/level/Level")&&x.name.equals("setBlock")){
                    InsnList i=new InsnList();load(i,1,2,3);i.add(call("storeAfterPlacement","(Z"+S+L+P+")Z"));m.instructions.insert(ins,i);n++;
                }require(n==1,"Expected one drink setBlock");changes++;
            }
        }
        return changes-before;
    }
}
