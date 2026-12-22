package net.latrox.reforging.currency;

import java.util.*;
import net.neoforged.neoforgespi.transformation.*;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import org.objectweb.asm.commons.*;

/** Client-only cosmetic adapter. No new registry entries, bank writes or rewards. */
public final class CurrencyVisualProvider implements ClassProcessorProvider, Opcodes {
    public static final Map<String,String> HASHES=Map.of(
        "dev/tysontheember/embersquesting/reward/MoneyReward","9878321963291f59e2c092cf77eaba2db94dee173bd7285a27a577356980a2c2",
        "dev/tysontheember/embersquesting/quest/tasks/MoneyTask","129af7253ec81f87679e1807516f9c0f06e3aa33381ea42af0c0c4eb613de2c5",
        "dev/tysontheember/embersquesting/client/ui/QuestScreen","f0f2c7d985aa399fd53432004231625043f0578c1bdc051db0d21bcd164c5e31",
        "dev/tysontheember/embersquesting/quest/Money","c5ca21b626c8ee8d05e62887a7678aa08e30e5a4199da1c6018a0bcf37f0afed",
        "com/lowdragmc/lowdraglib2/gui/ui/elements/TextElement$TextElementRenderer","3a75548fcae5b771565e199ac3a88d40a9a6394517ef1bf246aa0551dc645a12");
    // Exact original class bytes reviewed through Ember 1.11.0; earlier 1.1.0-1.10.0 guards remain.
    // No ranges or fallback rewriting: every other upstream revision still fails closed.
    public static final Map<String,Set<String>> REVIEWED_UPDATES=Map.of(
        "dev/tysontheember/embersquesting/reward/MoneyReward",Set.of(
            "670871e366257fd181fb8e14d710614a6d7e7c4e64a213c1e2df4c558fad9740"),
        "dev/tysontheember/embersquesting/quest/tasks/MoneyTask",Set.of(
            "cef21887ec775a7e86bec24ffb63f24c826560f22da3fbd61ec6b5339b642070",
            "f3b1d5b55ff6aefde5b29b6270f2f6816b5e4b124fc3fca4b03c9e928fb8d895"),
        "dev/tysontheember/embersquesting/quest/Money",Set.of(
            "c5863da8508ed55f87473bc983758d6164ff0b13d33b11024bca2da1205e99f9"),
        "dev/tysontheember/embersquesting/client/ui/QuestScreen",Set.of(
            "68260e1133ebdbcd1bbe78eb6e869406a4030e8400c11ac74cfbce88666d9b66",
            "95acc10215f097c80268638c6426c1307f9dea1401df6a9e6a893de0536b8b91",
            "d6d3fd6f76322d435259c3e03b2dff180a1da5109cf980ddaa2299fa38b18dd5",
            "a390b015a54e2e11cbf479f0f577a63ede83c7f8e091a54c46fce067ee22d4e6",
            "5f489e2f8105afc4141f5de8d7441bbf09fea8cb0389ed3cf231ba1a966f35ec",
            "c543ef6be98c780b3683fc3f6fd2da9e231d88bfdd344a8700f6dd2979bdca87",
            "a7246ca1f1ba66d16b0e720284594021af91af6b821a56d906040a74a32a497f"));
    public static final String STACK="net/minecraft/world/item/ItemStack";
    public static final String COMPONENTS="net/minecraft/core/component/DataComponents";
    public static final String COMPONENT="Lnet/minecraft/core/component/DataComponentType;";
    @Override public void createProcessors(Context context,Collector collector){collector.add(new Processor());}
    public static final class Processor implements ClassProcessor {
        public ProcessorName name(){return new ProcessorName("reforging","rc_visuals");}
        public Set<ProcessorName> runsBefore(){return Set.of(ClassProcessorIds.MIXIN);}
        public boolean handlesClass(SelectionContext context){return !context.empty()&&HASHES.containsKey(context.type().getInternalName());}
        public ComputeFlags processClass(TransformationContext context){
            verify(context.node().name,context.initialSha256());rewrite(context.node());
            context.audit("RC preview icons and main-journal wallet visibility; original Ember classes and economy unchanged on disk");
            org.slf4j.LoggerFactory.getLogger("ReForgingCurrency").info("[REFORGING] Applied exact RC presentation: "+context.node().name);
            return ComputeFlags.COMPUTE_FRAMES;
        }
    }
    public static void verify(String name,byte[] hash){
        String actual=HexFormat.of().formatHex(hash);
        if(!Objects.equals(HASHES.get(name),actual)
            &&!REVIEWED_UPDATES.getOrDefault(name,Set.of()).contains(actual))
            throw new IllegalStateException("ReForging RC visual adapter requires upstream review: "+name);
    }
    public static void rewrite(ClassNode node){
        if(!HASHES.containsKey(node.name))throw new IllegalArgumentException("Unrelated class "+node.name);
        if(node.name.endsWith("/TextElement$TextElementRenderer")){coloredCurrencyRenderer(node);return;}
        if(node.name.endsWith("/QuestScreen")){walletHeader(node);return;}
        if(node.name.endsWith("/Money")){currencyFont(node);return;}
        var method=node.methods.stream().filter(m->m.name.equals("icon")&&m.desc.equals("()L"+STACK+";")).findFirst().orElseThrow();
        long nuggets=0,constructors=0;
        for(var i:method.instructions){
            if(i instanceof FieldInsnNode f&&f.owner.equals("net/minecraft/world/item/Items")&&f.name.equals("GOLD_NUGGET"))nuggets++;
            if(i instanceof MethodInsnNode m&&m.owner.equals(STACK)&&m.name.equals("<init>"))constructors++;
        }
        if(nuggets!=1||constructors!=1)throw new IllegalStateException("Unexpected native currency icon body");
        // A transient vanilla stack with a custom client model, never inserted in
        // an inventory. Other paper/gold-nugget stacks retain their native models.
        var code=new InsnList();
        code.add(new TypeInsnNode(NEW,STACK));code.add(new InsnNode(DUP));
        code.add(new FieldInsnNode(GETSTATIC,"net/minecraft/world/item/Items","PAPER","Lnet/minecraft/world/item/Item;"));
        code.add(new MethodInsnNode(INVOKESPECIAL,STACK,"<init>","(Lnet/minecraft/world/level/ItemLike;)V",false));
        code.add(new VarInsnNode(ASTORE,1));
        code.add(new VarInsnNode(ALOAD,1));
        code.add(new FieldInsnNode(GETSTATIC,COMPONENTS,"ITEM_MODEL",COMPONENT));
        code.add(new LdcInsnNode("reforging:rc_icon"));
        code.add(new MethodInsnNode(INVOKESTATIC,"net/minecraft/resources/Identifier","parse","(Ljava/lang/String;)Lnet/minecraft/resources/Identifier;",false));
        code.add(new MethodInsnNode(INVOKEVIRTUAL,STACK,"set","("+COMPONENT+"Ljava/lang/Object;)Ljava/lang/Object;",false));code.add(new InsnNode(POP));
        code.add(new VarInsnNode(ALOAD,1));
        code.add(new FieldInsnNode(GETSTATIC,COMPONENTS,"ITEM_NAME",COMPONENT));
        code.add(new LdcInsnNode("reforging.currency.name"));
        code.add(new MethodInsnNode(INVOKESTATIC,"net/minecraft/network/chat/Component","translatable","(Ljava/lang/String;)Lnet/minecraft/network/chat/MutableComponent;",true));
        code.add(new MethodInsnNode(INVOKEVIRTUAL,STACK,"set","("+COMPONENT+"Ljava/lang/Object;)Ljava/lang/Object;",false));code.add(new InsnNode(POP));
        code.add(new VarInsnNode(ALOAD,1));code.add(new InsnNode(ARETURN));
        method.instructions=code;method.tryCatchBlocks.clear();
        if(method.localVariables!=null)method.localVariables.clear();
        method.maxLocals=2;method.maxStack=3;
    }
    static void coloredCurrencyRenderer(ClassNode node){
        // LDLib's AUTO/SDF/RASTER glyph pipeline deliberately retains alpha only.
        // A full-colour bitmap must use vanilla for BOTH measurement and drawing.
        // The predicate requires our explicit font and our PUA glyph, so normal
        // text (including foreign uses of the same code point) is unchanged.
        int count=0;
        for(var method:node.methods)if((method.name.equals("recompute")||method.name.equals("drawBackgroundAdditional"))&&(method.access&ACC_STATIC)!=0){
            for(var ins=method.instructions.getFirst();ins!=null;ins=ins.getNext()){
                if(ins instanceof MethodInsnNode call&&call.owner.equals("com/lowdragmc/lowdraglib2/client/font/LDFonts")&&call.name.equals("font")&&call.desc.equals("()Lnet/minecraft/client/gui/Font;")){
                    var input=new InsnList();input.add(new VarInsnNode(ALOAD,0));
                    input.add(new MethodInsnNode(INVOKEVIRTUAL,"com/lowdragmc/lowdraglib2/gui/ui/elements/TextElement","getText","()Lnet/minecraft/network/chat/Component;",false));
                    method.instructions.insertBefore(call,input);
                    call.owner=node.name;call.name="reforging$currencyFont";call.desc="(Lnet/minecraft/network/chat/Component;)Lnet/minecraft/client/gui/Font;";count++;
                }
            }
        }
        if(count!=2)throw new IllegalStateException("Unexpected native LDLib measurement/draw calls: "+count);
        try(var stream=CurrencyVisualProvider.class.getResourceAsStream("/reforging/templates/CurrencyFontTemplate.class")){
            if(stream==null)throw new IllegalStateException("Missing reviewed font selection template");
            var source=new ClassNode();new ClassReader(stream).accept(source,0);
            var mapped=new ClassNode();source.accept(new ClassRemapper(mapped,new SimpleRemapper(Opcodes.ASM9, source.name,node.name)));
            for(var method:mapped.methods)if(!method.name.equals("<init>")){
                if(node.methods.stream().anyMatch(m->m.name.equals(method.name)))throw new IllegalStateException("Template method collision");
                node.methods.add(method);
            }
        }catch(java.io.IOException e){throw new IllegalStateException(e);}
    }
    // Ember 1.11.0 retains the exact 1.4.0-1.10.0 updateHeader instructions, including the
    // guarded balance/shop local. Other new quest UI behavior is not rewritten.
    static void walletHeader(ClassNode node){
        var method=node.methods.stream().filter(m->m.name.equals("updateHeader")&&m.desc.equals("()V")).findFirst().orElseThrow();
        AbstractInsnNode selected=null;int matches=0;
        for(var ins:method.instructions){
            if(!(ins instanceof FieldInsnNode f)||!f.owner.equals(node.name)||!f.name.equals("balance"))continue;
            var load=ins.getNext();var branch=load==null?null:load.getNext();var enabled=branch==null?null:branch.getNext();
            if(load instanceof VarInsnNode v&&v.getOpcode()==ILOAD&&v.var==5
                &&branch instanceof JumpInsnNode j&&j.getOpcode()==IFEQ
                &&enabled instanceof MethodInsnNode call&&call.owner.equals("dev/tysontheember/embersquesting/quest/Money")&&call.name.equals("enabled")&&call.desc.equals("()Z")){
                selected=load;matches++;
            }
        }
        if(matches!=1)throw new IllegalStateException("Unexpected native wallet visibility body");
        // Preserve native shop behaviour for all foreign books. In ReForging's
        // main book only, show the same native balance throughout the journal.
        // Money.enabled() still gates visibility; no header text/bank edits.
        var extra=new InsnList();extra.add(new LdcInsnNode("main"));
        extra.add(new VarInsnNode(ALOAD,0));extra.add(new FieldInsnNode(GETFIELD,node.name,"bookId","Ljava/lang/String;"));
        extra.add(new MethodInsnNode(INVOKEVIRTUAL,"java/lang/String","equals","(Ljava/lang/Object;)Z",false));
        extra.add(new InsnNode(IOR));method.instructions.insert(selected,extra);
        method.maxStack=Math.max(method.maxStack,4);
    }
    static void currencyFont(ClassNode node){
        var method=node.methods.stream().filter(m->m.name.equals("text")&&m.desc.equals("(J)Lnet/minecraft/network/chat/MutableComponent;")).findFirst().orElseThrow();
        MethodInsnNode selected=null;int matches=0;
        for(var ins:method.instructions)if(ins instanceof MethodInsnNode call
            &&call.owner.equals("dev/tysontheember/embersquesting/quest/text/Markup")&&call.name.equals("component")
            &&ins.getPrevious() instanceof FieldInsnNode f&&f.owner.equals(node.name)&&f.name.equals("prefix")){selected=call;matches++;}
        if(matches!=1)throw new IllegalStateException("Unexpected native money prefix body");
        var skip=new LabelNode();var code=new InsnList();
        // Only our explicit glyph prefix receives the named font. Amounts,
        // suffixes and foreign currencies keep their native font and formatting.
        code.add(new VarInsnNode(ALOAD,0));code.add(new FieldInsnNode(GETFIELD,node.name,"prefix","Ljava/lang/String;"));
        code.add(new LdcInsnNode(0xE9F0));code.add(new MethodInsnNode(INVOKEVIRTUAL,"java/lang/String","indexOf","(I)I",false));
        code.add(new JumpInsnNode(IFLT,skip));
        code.add(new FieldInsnNode(GETSTATIC,"net/minecraft/network/chat/Style","EMPTY","Lnet/minecraft/network/chat/Style;"));
        code.add(new TypeInsnNode(NEW,"net/minecraft/network/chat/FontDescription$Resource"));code.add(new InsnNode(DUP));
        code.add(new LdcInsnNode("reforging:currency"));code.add(new MethodInsnNode(INVOKESTATIC,"net/minecraft/resources/Identifier","parse","(Ljava/lang/String;)Lnet/minecraft/resources/Identifier;",false));
        code.add(new MethodInsnNode(INVOKESPECIAL,"net/minecraft/network/chat/FontDescription$Resource","<init>","(Lnet/minecraft/resources/Identifier;)V",false));
        code.add(new MethodInsnNode(INVOKEVIRTUAL,"net/minecraft/network/chat/Style","withFont","(Lnet/minecraft/network/chat/FontDescription;)Lnet/minecraft/network/chat/Style;",false));
        code.add(new MethodInsnNode(INVOKEVIRTUAL,"net/minecraft/network/chat/MutableComponent","withStyle","(Lnet/minecraft/network/chat/Style;)Lnet/minecraft/network/chat/MutableComponent;",false));
        code.add(skip);method.instructions.insert(selected,code);method.maxStack=Math.max(method.maxStack,6);
    }
}
