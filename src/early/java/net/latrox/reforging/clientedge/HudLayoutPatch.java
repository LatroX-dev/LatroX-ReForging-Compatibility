package net.latrox.reforging.clientedge;

import java.io.InputStream;
import java.util.Map;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;

/** Exact-version frame-local docking; no modification of inventory effect rendering. */
final class HudLayoutPatch implements Opcodes {
    static final String STYLE="fuzs/stylisheffects/common/client/gui/screens/inventory/effects/AbstractMobEffectRenderer";
    static final String HANDLER="fuzs/stylisheffects/common/client/handler/EffectScreenHandler";
    static final String XAERO="xaero/common/events/ModClientEvents";
    static final String INFO="xaero/hud/minimap/info/render/InfoDisplayRenderer";
    static final String CONFIG="fuzs/stylisheffects/common/config/ClientConfig$EffectWidgetsConfig";
    static final String POS="fuzs/stylisheffects/common/config/ClientConfig$EffectPositionsConfig";
    static final String WINDOW="com/mojang/blaze3d/platform/Window";
    static final String BOTTOM="reforging$mapBottom", GUI="reforging$gui", WIDTH="reforging$width", HEIGHT="reforging$height", COLS="reforging$columns";
    static final Map<String,String> HASHES=Map.of(
        STYLE,"0169da6cc2b15d3dc5f4e3e3b7d67885300fd0bafcf93b63c7fe2b4939367ddb",
        HANDLER,"4d16ba816cd5036a7cea294f36dd654bc9806996e9fc33fdd315ec48b21214c7",
        XAERO,"70c50f3ec8953a2065967e426c5a9b9e614d7f4e15cb6ae4ed567c1fd55db1cf",
        INFO,"c452ac39bab47f2f1b07779168180404cec1740418208f159c7bd1553ff916ce");

    static void rewrite(ClassNode node) {
        if (node.name.equals(STYLE)) style(node);
        else if(node.name.equals(HANDLER)) clearAfter(node);
        else if(node.name.equals(XAERO)) resetBefore(node);
        else if(node.name.equals(INFO)) capture(node);
        else throw new IllegalArgumentException(node.name);
    }

    private static MethodNode method(ClassNode n,String name,String desc) {
        return n.methods.stream().filter(m -> m.name.equals(name)&&m.desc.equals(desc)).findFirst().orElseThrow();
    }
    private static InsnList reset() {
        InsnList c=new InsnList(); c.add(new InsnNode(ICONST_0));c.add(new FieldInsnNode(PUTSTATIC,STYLE,BOTTOM,"I"));return c;
    }
    private static void resetBefore(ClassNode node) {
        MethodNode m=method(node,"handleRenderModOverlay","(Lnet/minecraft/client/gui/GuiGraphicsExtractor;Lnet/minecraft/client/DeltaTracker;)V");
        m.instructions.insert(reset());
    }
    private static void clearAfter(ClassNode node) {
        MethodNode m=method(node,"renderStatusEffects","(Lnet/minecraft/client/gui/GuiGraphicsExtractor;Lnet/minecraft/client/DeltaTracker;)V");
        int returns=0;
        for(AbstractInsnNode n:m.instructions.toArray())if(n.getOpcode()==RETURN){m.instructions.insertBefore(n,reset());returns++;}
        if(returns!=1)throw new IllegalStateException("Unexpected Stylish handler exits: "+returns);
    }
    private static void capture(ClassNode node) {
        MethodNode m=method(node,"render","(Lxaero/hud/minimap/module/MinimapSession;Lxaero/hud/minimap/Minimap;IILnet/minecraft/core/BlockPos;IIFLnet/minecraft/client/gui/GuiGraphicsExtractor;)V");
        // Native locals:7 mapY in map-space,4 configured map width,16 next text baseline,
        // 8 ratio Minecraft GUI scale/minimap scale. All emitted text lines have been counted.
        int returns=0, lineAdvance=0;
        for(AbstractInsnNode n:m.instructions.toArray()){
            if(n instanceof VarInsnNode v&&v.getOpcode()==ISTORE&&v.var==16)lineAdvance++;
            if(n.getOpcode()==RETURN){
                InsnList c=new InsnList();
                c.add(new VarInsnNode(ILOAD,7));c.add(new VarInsnNode(ILOAD,4));c.add(new VarInsnNode(ILOAD,16));c.add(new VarInsnNode(FLOAD,8));
                c.add(new MethodInsnNode(INVOKESTATIC,STYLE,"reforging$captureBottom","(IIIF)I",false));
                c.add(new FieldInsnNode(PUTSTATIC,STYLE,BOTTOM,"I"));m.instructions.insertBefore(n,c);returns++;
            }
        }
        if(returns!=1||lineAdvance!=2||m.maxLocals!=32)throw new IllegalStateException("Unexpected Xaero text geometry "+returns+"/"+lineAdvance+"/"+m.maxLocals);
    }
    private static void copyTemplate(ClassNode node,String original,String name,String desc,int access) {
        try(InputStream in=HudLayoutPatch.class.getResourceAsStream("/net/latrox/reforging/clientedge/HudLayoutTemplate.class")){
            if(in==null)throw new IllegalStateException("Missing original pack layout template");
            ClassNode t=new ClassNode();new ClassReader(in).accept(t,0);
            MethodNode m=method(t,original,desc);m.name=name;m.access=access|ACC_STATIC|ACC_SYNTHETIC;node.methods.add(m);
        }catch(java.io.IOException e){throw new IllegalStateException(e);}
    }
    private static void intField(ClassNode node,String name,boolean stat){node.fields.add(new FieldNode((stat?ACC_PUBLIC|ACC_STATIC:ACC_PRIVATE)|ACC_SYNTHETIC,name,"I",null,null));}
    private static void style(ClassNode node) {
        if(node.fields.stream().anyMatch(f -> f.name.startsWith("reforging$")))throw new IllegalStateException("Already patched");
        intField(node,BOTTOM,true);intField(node,WIDTH,false);intField(node,HEIGHT,false);intField(node,COLS,false);
        node.fields.add(new FieldNode(ACC_PRIVATE|ACC_SYNTHETIC,GUI,"Z",null,null));
        copyTemplate(node,"captureBottom","reforging$captureBottom","(IIIF)I",ACC_PUBLIC);
        copyTemplate(node,"layout","reforging$layout","(IIIIIIIII)[I",ACC_PRIVATE);
        MethodNode init=method(node,"initGui","(Lnet/minecraft/client/gui/Gui;)V");
        for(AbstractInsnNode n:init.instructions.toArray())if(n.getOpcode()==RETURN){
            InsnList c=new InsnList();
            c.add(new VarInsnNode(ALOAD,0));c.add(new InsnNode(ICONST_1));c.add(new FieldInsnNode(PUTFIELD,STYLE,GUI,"Z"));
            for(String[] p:new String[][]{{WIDTH,"getGuiScaledWidth"},{HEIGHT,"getGuiScaledHeight"}}){
                c.add(new VarInsnNode(ALOAD,0));
                c.add(new MethodInsnNode(INVOKESTATIC,"net/minecraft/client/Minecraft","getInstance","()Lnet/minecraft/client/Minecraft;",false));
                c.add(new MethodInsnNode(INVOKEVIRTUAL,"net/minecraft/client/Minecraft","getWindow","()L"+WINDOW+";",false));
                c.add(new MethodInsnNode(INVOKEVIRTUAL,WINDOW,p[1],"()I",false));c.add(new FieldInsnNode(PUTFIELD,STYLE,p[0],"I"));
            }
            mBefore(init,n,c);
        }
        MethodNode screen=method(node,"initScreen","(Lnet/minecraft/client/gui/screens/inventory/AbstractContainerScreen;)V");
        InsnList sc=new InsnList();sc.add(new VarInsnNode(ALOAD,0));sc.add(new InsnNode(ICONST_0));sc.add(new FieldInsnNode(PUTFIELD,STYLE,GUI,"Z"));screen.instructions.insert(sc);
        MethodNode positions=method(node,"renderEffectWidgets","(Lnet/minecraft/client/gui/GuiGraphicsExtractor;Ljava/util/List;)V");
        InsnList c=new InsnList();LabelNode normal=new LabelNode();
        c.add(new VarInsnNode(ALOAD,0));c.add(new FieldInsnNode(GETFIELD,STYLE,GUI,"Z"));c.add(new JumpInsnNode(IFEQ,normal));
        for(String field:new String[]{WIDTH,HEIGHT}){c.add(new VarInsnNode(ALOAD,0));c.add(new FieldInsnNode(GETFIELD,STYLE,field,"I"));}
        c.add(new FieldInsnNode(GETSTATIC,STYLE,BOTTOM,"I"));
        c.add(new VarInsnNode(ALOAD,2));c.add(new MethodInsnNode(INVOKEINTERFACE,"java/util/List","size","()I",true));
        for(String name:new String[]{"getScaledWidth","getScaledHeight"}){c.add(new VarInsnNode(ALOAD,0));c.add(new MethodInsnNode(INVOKEVIRTUAL,STYLE,name,"()I",false));}
        for(String field:new String[]{"maxColumns","horizontalSpacing","verticalSpacing"}){
            c.add(new VarInsnNode(ALOAD,0));c.add(new FieldInsnNode(GETFIELD,STYLE,"config","L"+CONFIG+";"));
            c.add(new FieldInsnNode(GETFIELD,CONFIG,"effectPositions","L"+POS+";"));c.add(new FieldInsnNode(GETFIELD,POS,field,"I"));
        }
        c.add(new MethodInsnNode(INVOKESTATIC,STYLE,"reforging$layout","(IIIIIIIII)[I",false));
        int local=positions.maxLocals;positions.maxLocals++;
        c.add(new VarInsnNode(ASTORE,local));
        int index=0;for(String field:new String[]{"startY","screenHeight",COLS}){
            c.add(new VarInsnNode(ALOAD,0));c.add(new VarInsnNode(ALOAD,local));c.add(new InsnNode(ICONST_0+index++));c.add(new InsnNode(IALOAD));c.add(new FieldInsnNode(PUTFIELD,STYLE,field,"I"));
        }
        c.add(normal);positions.instructions.insert(c);
        MethodNode columns=method(node,"getMaxClampedColumns","()I");
        InsnList cc=new InsnList();LabelNode vanilla=new LabelNode();
        cc.add(new VarInsnNode(ALOAD,0));cc.add(new FieldInsnNode(GETFIELD,STYLE,GUI,"Z"));cc.add(new JumpInsnNode(IFEQ,vanilla));
        cc.add(new VarInsnNode(ALOAD,0));cc.add(new FieldInsnNode(GETFIELD,STYLE,COLS,"I"));cc.add(new JumpInsnNode(IFLE,vanilla));
        cc.add(new VarInsnNode(ALOAD,0));cc.add(new FieldInsnNode(GETFIELD,STYLE,COLS,"I"));cc.add(new InsnNode(IRETURN));cc.add(vanilla);columns.instructions.insert(cc);
    }
    private static void mBefore(MethodNode m,AbstractInsnNode n,InsnList c){m.instructions.insertBefore(n,c);}
}
