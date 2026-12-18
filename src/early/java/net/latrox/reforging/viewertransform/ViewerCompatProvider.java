package net.latrox.reforging.viewertransform;

import java.util.*;
import net.neoforged.neoforgespi.transformation.*;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;

/** Exact-version, in-memory compatibility; never includes or rewrites upstream JAR files. */
public final class ViewerCompatProvider implements ClassProcessorProvider, Opcodes {
    public static final String OWN="net/latrox/reforging/viewer/";
    public static final String CONFIG="Lmezz/jei/common/config/IIngredientFilterConfig;";
    public static final String SEARCH="com/leclowndu93150/thaumaturge/compat/jei/JeiSearchIndex";
    public static final String FTBX="dev/ftb/mods/ftbxmodcompat/ftbquests/jei/FTBQuestsJEIIntegration";
    public static final String ANVIL="mezz/jei/library/plugins/vanilla/anvil/AnvilRecipeCategory";
    public static final String WORLDGEN="de/larsensmods/jeiworldgen/util/OreGenDataBuilder";
    public static final String MOB_LOOT="jeresources/util/LootTableHelper";
    public static final Map<String,String> HASHES=Map.ofEntries(
        Map.entry(WORLDGEN,"992bd81b63f7debaad02d7f4db55cb84751120b1afa2fd0b3353ba8836cccbb2"),
        Map.entry(ANVIL,"a7621a7e418dafc03bf323d929422a4659b0e46c2b6233e01d3c485d36393b72"),
        Map.entry(FTBX,"46d235b9b0c0822063f1a18a99426c99209b8ad51f4fc618c3489d246fc7f125"),
        Map.entry("jeresources/util/VillagersHelper","25a73c33f6d7032505f9a7938092292fd50a2e7b2cdd197f4615071c5181ce25"),
        Map.entry("jeresources/collection/TradeList","949f3678d48d91dd4af24389f5c061ad648349d02b93b6dcdc65a7dee01d7452"),
        Map.entry("mekanism/client/recipe_viewer/jei/MekanismJEI","b810e7190314c158c67a2952b740e7efdf1d4dd70e7b989bd3ad13f8533f4482"),
        Map.entry("dev/emi/emi/jemi/impl/JemiIngredientAcceptor","7ca0248e37bbc6b720d13e4c80d74ca47c22772764dab16191ba6313d2d939e1"),
        Map.entry(SEARCH,"15bf2a51dc637efefbacae6c1cdc0e0c0a2846c72bd26ad18102d881e691105d"),
        Map.entry("net/minecraft/world/level/storage/loot/providers/number/BinomialDistributionGenerator","2bc861a9c795c56ee28e1d9934f22e644dd232789ce37511cf320594b4ba220b"),
        Map.entry("mezz/jei/gui/ingredients/IngredientFilter","fe0104d9d7339f9b15892e0b8301e37431ababf78289e7c448ee7711fa3608a6"),
        Map.entry(MOB_LOOT,"0d3d9d3dc005d96e194219163e0cfbd4e88a905320d53295518fb589963de6c2")
    );
    // JEI 29.53.0.115 changes ingredient visibility caching; JEI 29.54.0.116
    // removes R8 shrinking while preserving IngredientFilter.config and natively
    // preserving the AnvilRecipeCategory constructor receiver.
    public static final Map<String,Set<String>> REVIEWED_UPDATES=Map.of(
        "mezz/jei/gui/ingredients/IngredientFilter",Set.of(
            "3368b8dceecda9d9a9aaa000169ca782d24e269a748c64f519a34048fd2e520b",
            "b65154a999421312149a4706a7d34ee6b199f0fd4d0966cbed46277aa9fa322a"),
        ANVIL,Set.of(
            "760ffa1f35d68ec61510120c82c21410bb95c6c02b874282548365657c9bbf2d"),
        // Thaumaturge 1.1.0 has the four-argument JEI factory natively.
        SEARCH,Set.of("9324ddb1b30f128dd410e5f384ff6fc62198a3f9d81c8b17d4f5112b3c103735"),
        // XMod Compat 26.1.2.6 still accesses absent FTB Quests in this callback.
        FTBX,Set.of("5f53ac4146fc9524cafb3e8ae36091491eb67cf4a110c0a54896df195bf90930"));
    @Override public void createProcessors(Context context,Collector collector){collector.add(new Processor());}
    public static final class Processor implements ClassProcessor {
        @Override public ProcessorName name(){return new ProcessorName("reforging","viewer_compat");}
        @Override public Set<ProcessorName> runsBefore(){return Set.of(ClassProcessorIds.MIXIN);}
        @Override public boolean handlesClass(SelectionContext c){return !c.empty()&&HASHES.containsKey(c.type().getInternalName())&&(c.type().getInternalName().equals(WORLDGEN)||net.neoforged.fml.loading.FMLEnvironment.getDist().isClient());}
        @Override public ComputeFlags processClass(TransformationContext c){
            String expected=HASHES.get(c.node().name),actual=HexFormat.of().formatHex(c.initialSha256());
            if(!Objects.equals(expected,actual)&&!REVIEWED_UPDATES.getOrDefault(c.node().name,Set.of()).contains(actual))throw new IllegalStateException("ReForging viewer compatibility requires review after upstream update: "+c.node().name+" SHA256 "+actual);
            if(c.node().name.equals(ANVIL)&&!preserveConstructorReceiver(c.node())){
                c.audit("Verified native JEI AnvilRecipeCategory constructor preserves receiver; no rewrite needed");
                org.slf4j.LoggerFactory.getLogger("ReForgingViewerCompat").info("[REFORGING] Verified native viewer compatibility (no rewrite): "+c.node().name);
                return ComputeFlags.NO_REWRITE;
            }
            if(!c.node().name.equals(ANVIL))rewrite(c.node());
            c.audit("Applied exact-version ReForging viewer compatibility; original JAR remains unchanged");
            org.slf4j.LoggerFactory.getLogger("ReForgingViewerCompat").info("[REFORGING] Applied separate viewer compatibility: "+c.node().name);
            return c.node().name.equals(MOB_LOOT)||c.node().name.equals("jeresources/util/VillagersHelper")||c.node().name.equals("mekanism/client/recipe_viewer/jei/MekanismJEI")||c.node().name.equals(SEARCH)||c.node().name.equals(FTBX)||c.node().name.equals(ANVIL)||c.node().name.equals(WORLDGEN)?ComputeFlags.COMPUTE_FRAMES:ComputeFlags.COMPUTE_MAXS;
        }
    }
    static void check(boolean value,String message){if(!value)throw new IllegalStateException(message);}
    static MethodNode method(ClassNode c,String name,String desc){return c.methods.stream().filter(m->m.name.equals(name)&&m.desc.equals(desc)).findFirst().orElseThrow();}
    public static void rewrite(ClassNode c){
        switch(c.name){
            case MOB_LOOT -> jerOptionalMobLoot(c);
            case "jeresources/util/VillagersHelper" -> jerRegistries(c);
            case "jeresources/collection/TradeList" -> jerLoot(c);
            case "mekanism/client/recipe_viewer/jei/MekanismJEI" -> mekanism(c);
            case "dev/emi/emi/jemi/impl/JemiIngredientAcceptor" -> semi(c);
            case SEARCH -> thaumaturge(c);
            case FTBX -> optionalQuests(c);
            case ANVIL -> preserveConstructorReceiver(c);
            case WORLDGEN -> skipDisabledWorldgen(c);
            case "mezz/jei/gui/ingredients/IngredientFilter" -> jeiConfig(c);
            case "net/minecraft/world/level/storage/loot/providers/number/BinomialDistributionGenerator" -> {
                var f=c.fields.stream().filter(x->x.name.equals("n")).findFirst().orElseThrow();
                check(f.desc.equals("Lnet/minecraft/world/level/storage/loot/providers/number/NumberProvider;"),"Unexpected binomial n field");
                f.access=(f.access&~(ACC_PRIVATE|ACC_PROTECTED))|ACC_PUBLIC;
            }
            default -> throw new IllegalArgumentException("Unrelated target "+c.name);
        }
    }
    /** Preserve this for Lychee's field initializer; return false when un-shrunk JEI preserves it natively. */
    static boolean preserveConstructorReceiver(ClassNode c){
        var m=method(c,"<init>","(Lmezz/jei/api/helpers/IGuiHelper;)V");
        int overwritten=0,baseCalls=0,receiverLoads=0,slot=m.maxLocals;
        for(var n:m.instructions){
            if(n instanceof VarInsnNode v&&v.var==0&&v.getOpcode()>=ISTORE&&v.getOpcode()<=ASTORE)overwritten++;
            if(n instanceof VarInsnNode v&&v.var==0&&v.getOpcode()==ALOAD)receiverLoads++;
            if(n instanceof IincInsnNode i&&i.var==0)throw new IllegalStateException("Unexpected receiver increment");
            if(n instanceof MethodInsnNode k&&k.getOpcode()==INVOKESPECIAL&&k.name.equals("<init>")&&k.owner.equals(c.superName))baseCalls++;
        }
        if(overwritten==0&&baseCalls==1&&receiverLoads>=1&&slot==2)return false;
        check(overwritten==1&&baseCalls==1&&slot==3,"Unexpected JEI Anvil constructor layout");
        for(var n:m.instructions)if(n instanceof VarInsnNode v&&v.var==0)v.var=slot;
        if(m.localVariables!=null)for(var v:m.localVariables)if(v.index==0)v.index=slot;
        var keep=new InsnList();keep.add(new VarInsnNode(ALOAD,0));keep.add(new VarInsnNode(ASTORE,slot));m.instructions.insert(keep);
        m.maxLocals=slot+1;
        return true;
    }
    /** A constant zero count guarantees no placements; keep every active feature unchanged. */
    static void skipDisabledWorldgen(ClassNode c){
        var m=method(c,"fromRaw","(Ljava/util/Map;Ljava/util/Map;Ljava/util/Set;Lnet/minecraft/server/MinecraftServer;)Lde/larsensmods/jeiworldgen/client/OreGenData;");
        VarInsnNode anchor=null;LabelNode loop=null;int anchors=0,loops=0;
        for(var n:m.instructions){
            if(n instanceof MethodInsnNode k&&k.owner.equals("net/minecraft/world/level/levelgen/placement/PlacedFeature")&&k.name.equals("placement")&&k.desc.equals("()Ljava/util/List;")){
                var next=n.getNext();while(next!=null&&next.getOpcode()<0)next=next.getNext();
                check(next instanceof VarInsnNode v&&v.getOpcode()==ASTORE&&v.var==14,"Worldgen placement local changed");anchor=(VarInsnNode)next;anchors++;
            }
            if(n instanceof VarInsnNode v&&v.getOpcode()==ASTORE&&v.var==10){
                var prev=n.getPrevious();while(prev!=null&&prev.getOpcode()<0)prev=prev.getPrevious();
                var load=prev==null?null:prev.getPrevious();while(load!=null&&load.getOpcode()<0)load=load.getPrevious();
                if(load instanceof VarInsnNode l&&l.getOpcode()==ALOAD&&l.var==9){
                    var next=n.getNext();while(next!=null&&!(next instanceof LabelNode))next=next.getNext();
                    check(next instanceof LabelNode,"Worldgen loop label missing");loop=(LabelNode)next;loops++;
                }
            }
        }
        check(anchors==1&&loops==1,"Unexpected JEI Worldgen loop shape");
        var code=new InsnList();code.add(new VarInsnNode(ALOAD,14));code.add(new MethodInsnNode(INVOKESTATIC,c.name,"reforging$disabledPlacement","(Ljava/util/List;)Z",false));code.add(new JumpInsnNode(IFNE,loop));m.instructions.insert(anchor,code);
        try(var in=ViewerCompatProvider.class.getResourceAsStream("DisabledPlacementTemplate.class")){
            check(in!=null,"Missing own worldgen template");var donor=new ClassNode();new ClassReader(in).accept(donor,0);
            var copy=method(donor,"reforging$disabledPlacement","(Ljava/util/List;)Z");
            check(c.methods.stream().noneMatch(x->x.name.equals(copy.name)),"Worldgen guard already applied");c.methods.add(copy);
        }catch(java.io.IOException e){throw new IllegalStateException("Cannot read own worldgen template",e);}
    }
    static void optionalQuests(ClassNode c){
        var m=method(c,"onRuntimeAvailable","(Lmezz/jei/api/runtime/IJeiRuntime;)V");
        MethodInsnNode anchor=null;int sites=0;
        for(var n:m.instructions)if(n instanceof MethodInsnNode k&&k.owner.equals("dev/ftb/mods/ftbquests/client/ClientQuestFile")&&k.name.equals("exists")&&k.desc.equals("()Z")){anchor=k;sites++;}
        check(sites==1,"Expected one optional FTB Quests runtime access");
        var code=new InsnList();var available=new LabelNode();
        code.add(new FieldInsnNode(GETSTATIC,"dev/ftb/mods/ftbxmodcompat/FTBXModCompat","isFTBQuestsLoaded","Z"));
        code.add(new JumpInsnNode(IFNE,available));code.add(new InsnNode(RETURN));code.add(available);
        m.instructions.insertBefore(anchor,code);
    }
    /** An absent entity loot table is valid; preserve all present tables and sheep variants. */
    static void jerOptionalMobLoot(ClassNode c){
        var m=method(c,"getAllMobLootTables","()Ljava/util/Map;");
        check(m.tryCatchBlocks.isEmpty(),"Unexpected JER mob-table exception handling");
        var ops=new ArrayList<AbstractInsnNode>();
        for(var i:m.instructions)if(i.getOpcode()>=0)ops.add(i);
        MethodInsnNode get=null;LabelNode loop=null;int sites=0,guards=0;
        for(int i=0;i<ops.size();i++){
            var n=ops.get(i);
            if(n instanceof MethodInsnNode k&&k.owner.equals("java/util/Optional")&&k.name.equals("isPresent"))guards++;
            if(n instanceof MethodInsnNode k&&k.owner.equals("net/minecraft/world/entity/EntityType")&&k.name.equals("getDefaultLootTable")){
                check(k.getOpcode()==INVOKEVIRTUAL&&k.desc.equals("()Ljava/util/Optional;"),"Changed JER entity loot API");
                check(i>=2&&i+5<ops.size(),"Truncated JER mob-table call");
                check(ops.get(i-2) instanceof VarInsnNode a&&a.getOpcode()==ALOAD&&a.var==0&&ops.get(i-1) instanceof VarInsnNode b&&b.getOpcode()==ALOAD&&b.var==2,"Changed JER builder/entity locals");
                check(ops.get(i+1) instanceof MethodInsnNode g&&g.getOpcode()==INVOKEVIRTUAL&&g.owner.equals("java/util/Optional")&&g.name.equals("get")&&g.desc.equals("()Ljava/lang/Object;"),"Changed JER optional access");
                check(ops.get(i+2) instanceof TypeInsnNode t&&t.getOpcode()==CHECKCAST&&t.desc.equals("net/minecraft/resources/ResourceKey"),"Changed JER loot-key cast");
                check(ops.get(i+3) instanceof VarInsnNode a&&a.getOpcode()==ALOAD&&a.var==2,"Changed JER table entity");
                check(ops.get(i+4) instanceof MethodInsnNode a&&a.getOpcode()==INVOKEVIRTUAL&&a.owner.equals("jeresources/util/MobTableBuilder")&&a.name.equals("add")&&a.desc.equals("(Lnet/minecraft/resources/ResourceKey;Lnet/minecraft/world/entity/EntityType;)V"),"Changed JER mob-table builder");
                check(ops.get(i+5) instanceof JumpInsnNode j&&j.getOpcode()==GOTO,"Changed JER mob-table loop");
                get=(MethodInsnNode)ops.get(i+1);loop=((JumpInsnNode)ops.get(i+5)).label;sites++;
            }
        }
        check(sites==1&&guards==0,"Expected one unguarded JER optional table access");
        var code=new InsnList();var present=new LabelNode();
        code.add(new InsnNode(DUP));
        code.add(new MethodInsnNode(INVOKEVIRTUAL,"java/util/Optional","isPresent","()Z",false));
        code.add(new JumpInsnNode(IFNE,present));
        code.add(new InsnNode(POP2));
        code.add(new JumpInsnNode(GOTO,loop));code.add(present);
        m.instructions.insertBefore(get,code);
    }
    static void jerRegistries(ClassNode c){
        var m=method(c,"initRegistry","(Ljeresources/registry/VillagerRegistry;)V");
        AbstractInsnNode anchor=null;int old=0;
        for(var n:m.instructions){
            if(n instanceof MethodInsnNode k&&k.owner.equals("net/minecraft/client/multiplayer/ClientLevel")&&k.name.equals("registryAccess"))old++;
            if(n instanceof FieldInsnNode f&&f.owner.equals("net/minecraft/core/registries/BuiltInRegistries")&&f.name.equals("VILLAGER_PROFESSION")){anchor=n;break;}
        }
        check(anchor!=null&&old==2,"Unexpected JER registry prefix");
        while(m.instructions.getFirst()!=anchor)m.instructions.remove(m.instructions.getFirst());
        if(m.localVariables!=null)m.localVariables.clear();
        var code=new InsnList();var available=new LabelNode();
        code.add(new MethodInsnNode(INVOKESTATIC,OWN+"TradeRegistryAccess","find","()Lnet/minecraft/core/RegistryAccess;",false));
        code.add(new VarInsnNode(ASTORE,3));code.add(new VarInsnNode(ALOAD,3));code.add(new JumpInsnNode(IFNONNULL,available));code.add(new InsnNode(RETURN));code.add(available);
        for(int i=0;i<2;i++){
            code.add(new VarInsnNode(ALOAD,3));code.add(new FieldInsnNode(GETSTATIC,"net/minecraft/core/registries/Registries",i==0?"TRADE_SET":"VILLAGER_TRADE","Lnet/minecraft/resources/ResourceKey;"));
            code.add(new MethodInsnNode(INVOKEINTERFACE,"net/minecraft/core/RegistryAccess","lookupOrThrow","(Lnet/minecraft/resources/ResourceKey;)Lnet/minecraft/core/Registry;",true));code.add(new VarInsnNode(ASTORE,i+1));
        }
        m.instructions.insertBefore(anchor,code);
    }
    static void jerLoot(ClassNode c){
        var m=method(c,"addTrades","(Ljava/util/List;)V");int changed=0;
        for(var n:m.instructions.toArray())if(n instanceof MethodInsnNode k&&k.name.equals("<init>")){
            String name=null,desc=null;
            if(k.owner.equals("net/minecraft/world/level/storage/loot/LootParams$Builder")&&k.desc.equals("(Lnet/minecraft/server/level/ServerLevel;)V")){name="currentLevel";desc="()Lnet/minecraft/server/level/ServerLevel;";}
            else if(k.owner.equals("net/minecraft/world/level/storage/loot/LootContext")&&k.desc.equals("(Lnet/minecraft/world/level/storage/loot/LootParams;Lnet/minecraft/util/RandomSource;Lnet/minecraft/core/HolderGetter$Provider;)V")){name="currentLootData";desc="()Lnet/minecraft/core/HolderGetter$Provider;";}
            if(name!=null){check(n.getPrevious().getOpcode()==ACONST_NULL,"Unexpected JER constructor argument");m.instructions.set(n.getPrevious(),new MethodInsnNode(INVOKESTATIC,OWN+"TradeLootContext",name,desc,false));changed++;}
        }
        check(changed==2,"Expected two JER loot arguments");
    }
    static void mekanism(ClassNode c){
        var m=method(c,"shouldLoad","()Z");
        var op=new ArrayList<Integer>();for(var n:m.instructions)if(n.getOpcode()>=0)op.add(n.getOpcode());
        check(op.equals(List.of(GETSTATIC,GETFIELD,INVOKEVIRTUAL,IFNE,ICONST_1,GOTO,ICONST_0,IRETURN)),"Unexpected Mekanism fallback predicate");
        m.instructions.clear();m.tryCatchBlocks.clear();if(m.localVariables!=null)m.localVariables.clear();
        var nativeCheck=new LabelNode();var start=new LabelNode();var end=new LabelNode();var missing=new LabelNode();
        var code=m.instructions;
        code.add(new FieldInsnNode(GETSTATIC,"mekanism/common/Mekanism","hooks","Lmekanism/common/integration/MekanismHooks;"));
        code.add(new FieldInsnNode(GETFIELD,"mekanism/common/integration/MekanismHooks","emi","Lmekanism/common/integration/MekanismHooks$IntegrationInfo;"));
        code.add(new MethodInsnNode(INVOKEVIRTUAL,"mekanism/common/integration/MekanismHooks$IntegrationInfo","isLoaded","()Z",false));
        code.add(new JumpInsnNode(IFNE,nativeCheck));code.add(new InsnNode(ICONST_1));code.add(new InsnNode(IRETURN));code.add(nativeCheck);code.add(start);
        code.add(new LdcInsnNode("mekanism.client.recipe_viewer.emi.MekanismEmi"));code.add(new InsnNode(ICONST_0));code.add(new LdcInsnNode(Type.getObjectType(c.name)));
        code.add(new MethodInsnNode(INVOKEVIRTUAL,"java/lang/Class","getClassLoader","()Ljava/lang/ClassLoader;",false));
        code.add(new MethodInsnNode(INVOKESTATIC,"java/lang/Class","forName","(Ljava/lang/String;ZLjava/lang/ClassLoader;)Ljava/lang/Class;",false));
        code.add(new InsnNode(POP));code.add(end);code.add(new InsnNode(ICONST_0));code.add(new InsnNode(IRETURN));code.add(missing);code.add(new InsnNode(POP));code.add(new InsnNode(ICONST_1));code.add(new InsnNode(IRETURN));
        m.tryCatchBlocks.add(new TryCatchBlockNode(start,end,missing,"java/lang/ClassNotFoundException"));
    }
    static void semi(ClassNode c){
        int seeded=0,cleared=0;
        for(var m:c.methods)if(m.name.equals("coerceStacks"))for(var n:m.instructions.toArray()){
            if(n instanceof VarInsnNode v&&v.getOpcode()==ASTORE&&v.var==8&&n.getPrevious() instanceof MethodInsnNode k&&k.owner.equals("dev/emi/emi/jemi/impl/JemiTooltipBuilder")&&k.name.equals("<init>")){
                var code=new InsnList();code.add(new VarInsnNode(ALOAD,8));code.add(new VarInsnNode(ALOAD,6));code.add(new MethodInsnNode(INVOKEVIRTUAL,"dev/emi/emi/jemi/impl/JemiTooltipBuilder","addAll","(Ljava/util/Collection;)V",false));m.instructions.insert(n,code);seeded++;
            }
            if(n instanceof MethodInsnNode k&&k.owner.equals("mezz/jei/api/gui/ingredient/IRecipeSlotRichTooltipCallback")&&k.name.equals("onRichTooltip")){
                var code=new InsnList();code.add(new VarInsnNode(ALOAD,6));code.add(new MethodInsnNode(INVOKEINTERFACE,"java/util/List","clear","()V",true));m.instructions.insert(n,code);cleared++;
            }
        }
        check(seeded==1&&cleared==1,"Unexpected SEMI callback sites");
    }
    static void jeiConfig(ClassNode c){
        check(c.interfaces.stream().noneMatch(i->i.equals(OWN+"IngredientFilterConfigAccess")),"Duplicate own interface");
        check(c.fields.stream().anyMatch(f->f.name.equals("config")&&f.desc.equals(CONFIG)),"JEI filter config field absent");
        check(c.methods.stream().noneMatch(m->m.name.equals("reforging$ingredientFilterConfig")),"Duplicate own accessor");
        c.interfaces.add(OWN+"IngredientFilterConfigAccess");
        var m=new MethodNode(ACC_PUBLIC|ACC_SYNTHETIC,"reforging$ingredientFilterConfig","()"+CONFIG,null,null);
        m.instructions.add(new VarInsnNode(ALOAD,0));m.instructions.add(new FieldInsnNode(GETFIELD,c.name,"config",CONFIG));m.instructions.add(new InsnNode(ARETURN));c.methods.add(m);
    }
    static void thaumaturge(ClassNode c){
        var refresh=c.methods.stream().filter(m->m.name.equals("refresh")).findFirst().orElseThrow();int fixed=0,nativeFactory=0;
        for(var n:refresh.instructions.toArray())if(n instanceof MethodInsnNode k&&k.owner.equals("mezz/jei/gui/ingredients/ListElementInfo")&&k.name.equals("createFromElement")){
            String old="(Lmezz/jei/gui/ingredients/IListElement;Lmezz/jei/api/runtime/IIngredientManager;Lmezz/jei/api/helpers/IModIdHelper;)Lmezz/jei/gui/ingredients/IListElementInfo;";
            String current=old.replace("Lmezz/jei/api/helpers/IModIdHelper;",CONFIG+"Lmezz/jei/api/helpers/IModIdHelper;");
            if(k.desc.equals(current)){
                // Preserve upstream's fixed same-filter config access. Only the
                // separate JEMI search-cache bridge below is still needed.
                nativeFactory++;
                continue;
            }
            check(k.desc.equals(old),"Unexpected JEI factory descriptor");
            var helper=n.getPrevious();check(helper instanceof MethodInsnNode h&&h.name.equals("thaumaturge$modIdHelper"),"Missing same-filter helper");
            var cast=helper.getPrevious();var load=cast.getPrevious();check(cast instanceof TypeInsnNode t&&t.getOpcode()==CHECKCAST&&load instanceof VarInsnNode v&&v.getOpcode()==ALOAD&&v.var==0,"Unexpected filter receiver");
            var code=new InsnList();code.add(new VarInsnNode(ALOAD,0));code.add(new TypeInsnNode(CHECKCAST,OWN+"IngredientFilterConfigAccess"));code.add(new MethodInsnNode(INVOKEINTERFACE,OWN+"IngredientFilterConfigAccess","reforging$ingredientFilterConfig","()"+CONFIG,true));refresh.instructions.insertBefore(load,code);
            k.desc=old.replace("Lmezz/jei/api/helpers/IModIdHelper;",CONFIG+"Lmezz/jei/api/helpers/IModIdHelper;");fixed++;
        }
        check(fixed+nativeFactory==1,"Expected one reviewed JEI factory call");
        var reindex=method(c,"reindex","(Lmezz/jei/api/runtime/IJeiRuntime;Lmezz/jei/api/runtime/IIngredientManager;Ljava/util/function/Predicate;)V");
        var code=new InsnList();var fallback=new LabelNode();
        code.add(new LdcInsnNode("dev.emi.emi.jemi.runtime.JemiIngredientFilter"));code.add(new VarInsnNode(ALOAD,0));code.add(new MethodInsnNode(INVOKEINTERFACE,"mezz/jei/api/runtime/IJeiRuntime","getIngredientFilter","()Lmezz/jei/api/runtime/IIngredientFilter;",true));
        code.add(new MethodInsnNode(INVOKEVIRTUAL,"java/lang/Object","getClass","()Ljava/lang/Class;",false));code.add(new MethodInsnNode(INVOKEVIRTUAL,"java/lang/Class","getName","()Ljava/lang/String;",false));code.add(new MethodInsnNode(INVOKEVIRTUAL,"java/lang/String","equals","(Ljava/lang/Object;)Z",false));code.add(new JumpInsnNode(IFEQ,fallback));
        code.add(new VarInsnNode(ALOAD,2));code.add(new MethodInsnNode(INVOKESTATIC,OWN+"EmiAspectSearch","refresh","(Ljava/util/function/Predicate;)V",false));code.add(new InsnNode(RETURN));code.add(fallback);code.add(new FrameNode(F_SAME,0,null,0,null));reindex.instructions.insert(code);
    }
}
