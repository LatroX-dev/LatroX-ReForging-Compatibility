package net.latrox.reforging.oritechsplicer;

import com.java.beipuo.applied_oritech.blockentity.AOGridAddonBlockEntity;
import com.java.beipuo.applied_oritech.blockentity.MEAddonBlockEntity;
import java.io.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.function.Supplier;
import java.util.function.BooleanSupplier;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.util.Mth;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.common.CommonHooks;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import rearth.oritech.api.splicer.*;
import rearth.oritech.block.behavior.MachineAddonSplicerBehavior;

/** Public Splicer API adapter. No client classes and no block/world work during construction. */
@Mod("reforging_oritech_splicer")
public final class AppliedOritechSplicerCompat {
    public static final Logger LOG=LoggerFactory.getLogger("ReForging/OritechSplicer");
    private static final ThreadLocal<IdentityHashMap<Object,Integer>> ACTIVE=ThreadLocal.withInitial(IdentityHashMap::new);
    public static final Identifier ID=Identifier.fromNamespaceAndPath("reforging","applied_oritech_splicer");
    private static final String NATIVE_OPERATION="rearth.oritech.block.behavior.MachineAddonSplicerBehavior$AddonOperation";
    public static volatile boolean usesNativeSplicer;
    // Reviewed Oritech 2.0.0-exp13/exp14 and 2.0.0-exp15 AddonSplicerBlockEntity hashes (doShrink/SplicerOperation unchanged).
    private static final Set<String> REVIEWED_SPLICER_ENTITY_HASHES=Set.of(
        "5c810fe640c5efc77eec23b07ef69b6eaa60bbffbee547f400693a16465fac30",
        "3a45309c5f3d5ebbd8a428e55a475ab023ae42528fc7fce52e53f89ed16bfd25");
    public static final Map<String,Set<String>> ORIGINALS=Map.ofEntries(
        Map.entry("com/java/beipuo/applied_oritech/mixin/AddonSplicerBlockEntityMixin.class",Set.of("613b0ff286f1bd3b3f4df4be08f70bea6be7a89e8c5388a903d2c21f8d10011c")),
        Map.entry("com/java/beipuo/applied_oritech/blockentity/AOGridAddonBlockEntity.class",Set.of("d63431efa6a66921003c4d324f99adbf080db1f25ca6ed3c7a0e7f25f2f41766")),
        Map.entry("com/java/beipuo/applied_oritech/blockentity/MEAddonBlockEntity.class",Set.of("c737a6104af41a6f0cdf73c576526e21b0e1b58b054f9dfbf6036a99c887bd8f")),
        Map.entry("rearth/oritech/api/splicer/SplicerBehavior.class",Set.of("f19923648df3e998443b51f4bbc0b1b38a48129ad93854df8f1c2b77411e1d2c")),
        Map.entry("rearth/oritech/api/splicer/SplicerBehaviors.class",Set.of("2ed955134301ec82273e65c03f7fedd5859adaa946b40b4f78a480930eb5b969")),
        Map.entry("rearth/oritech/api/splicer/SplicerContext.class",Set.of("d95d325f6e9afacc3d1d63dc932612fc799c50c04f493cf558f4e9fafe759e26")),
        Map.entry("rearth/oritech/api/splicer/SplicerOperation.class",Set.of("732c266e4b5651844adf4c74ff11fdad778ad1874954c3f9d0f0c3bb06932c45")),
        Map.entry("rearth/oritech/block/behavior/MachineAddonSplicerBehavior.class",Set.of("ba095b87cc73c67c676b53c9fb5252208b00fbf928c52cb31816a8a1dbf264c6")),
        Map.entry("rearth/oritech/block/behavior/MachineAddonSplicerBehavior$AddonOperation.class",Set.of("ddeddd87dcc42554da847fb083fec23040eade0bb01e0dcf08d54c1963170a90")),
        Map.entry("rearth/oritech/block/entity/interaction/AddonSplicerBlockEntity.class",REVIEWED_SPLICER_ENTITY_HASHES));
    // Reviewed Applied Oritech 1.0.7fix and 1.0.9 native splicer classes (ME addon drop + SplicerOperation scope handled natively).
    public static final Map<String,Set<String>> NATIVE_ORIGINALS=Map.ofEntries(
        Map.entry("com/java/beipuo/applied_oritech/mixin/AddonSplicerBlockEntityMixin.class",Set.of(
            "26771c178038e25e041d4ae705957f1cebcf9f698c1e067ab134a5b3acb304d7",
            "ccfcdef1d7aeb1a7cca590c2f44e18f9e42e3a1a06a40769efbedc27ed8abff6")),
        Map.entry("com/java/beipuo/applied_oritech/mixin/MachineAddonSplicerOperationMixin.class",Set.of(
            "857a3c374ec46ecabda9e05ff9f075001be62ea0d37072b63de092823a922807",
            "d127e10b0e51cd7e313e63ebd4d6fd6d79c849c56633d15591afc1fbf2ae9091")),
        Map.entry("com/java/beipuo/applied_oritech/blockentity/AOGridAddonBlockEntity.class",Set.of(
            "d63431efa6a66921003c4d324f99adbf080db1f25ca6ed3c7a0e7f25f2f41766",
            "3ac799f5d9f93d3196e346e5d20564d86087f1f2781eedee5274ec5cdf753038")),
        Map.entry("com/java/beipuo/applied_oritech/blockentity/MEAddonBlockEntity.class",Set.of(
            "c737a6104af41a6f0cdf73c576526e21b0e1b58b054f9dfbf6036a99c887bd8f",
            "5b149528ea430ef68b3c86c29cd619a88929bdda10d05731b36713f21d367276")),
        Map.entry("rearth/oritech/api/splicer/SplicerBehavior.class",Set.of("f19923648df3e998443b51f4bbc0b1b38a48129ad93854df8f1c2b77411e1d2c")),
        Map.entry("rearth/oritech/api/splicer/SplicerBehaviors.class",Set.of("2ed955134301ec82273e65c03f7fedd5859adaa946b40b4f78a480930eb5b969")),
        Map.entry("rearth/oritech/api/splicer/SplicerContext.class",Set.of("d95d325f6e9afacc3d1d63dc932612fc799c50c04f493cf558f4e9fafe759e26")),
        Map.entry("rearth/oritech/api/splicer/SplicerOperation.class",Set.of("732c266e4b5651844adf4c74ff11fdad778ad1874954c3f9d0f0c3bb06932c45")),
        Map.entry("rearth/oritech/block/behavior/MachineAddonSplicerBehavior.class",Set.of("ba095b87cc73c67c676b53c9fb5252208b00fbf928c52cb31816a8a1dbf264c6")),
        Map.entry("rearth/oritech/block/behavior/MachineAddonSplicerBehavior$AddonOperation.class",Set.of("ddeddd87dcc42554da847fb083fec23040eade0bb01e0dcf08d54c1963170a90")),
        Map.entry("rearth/oritech/block/entity/interaction/AddonSplicerBlockEntity.class",REVIEWED_SPLICER_ENTITY_HASHES));
    public AppliedOritechSplicerCompat(IEventBus bus){bus.addListener(this::setup);}
    private void setup(FMLCommonSetupEvent event){event.enqueueWork(AppliedOritechSplicerCompat::register);}
    public static boolean matchesOriginals(Map<String,Set<String>> expected){
        for(var entry:expected.entrySet())try(var stream=AppliedOritechSplicerCompat.class.getClassLoader().getResourceAsStream(entry.getKey())){
            if(stream==null||!entry.getValue().contains(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(stream.readAllBytes()))))return false;
        }catch(IOException error){throw new UncheckedIOException(error);}catch(java.security.NoSuchAlgorithmException error){throw new AssertionError(error);}
        return true;
    }
    public static void verifyOriginals() {
        for(var entry:ORIGINALS.entrySet())try(var stream=AppliedOritechSplicerCompat.class.getClassLoader().getResourceAsStream(entry.getKey())){
            require(stream!=null&&entry.getValue().contains(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(stream.readAllBytes()))),"Changed upstream splicer dependency: "+entry.getKey());
        }catch(IOException error){throw new UncheckedIOException(error);}catch(java.security.NoSuchAlgorithmException error){throw new AssertionError(error);}
    }
    public static void register(){
        // Applied Oritech 1.0.7fix and 1.0.9 natively scope SplicerOperation.execute and drop ME
        // addon block items inside MachineAddonSplicerBehavior$AddonOperation. Do not wrap
        // the native operation a second time when those reviewed classes are active.
        if(matchesOriginals(NATIVE_ORIGINALS)){
            usesNativeSplicer=true;
            LOG.info("Using reviewed native Applied Oritech SplicerOperation integration");
            return;
        }
        usesNativeSplicer=false;
        verifyOriginals();
        // Priority 1 is immediately above the native machine_addons behavior at 0.
        // Higher-priority third-party operations retain their normal precedence.
        SplicerBehaviors.register(ID,1,AppliedOritechSplicerCompat::findOperation);
    }
    private static Optional<SplicerOperation> findOperation(SplicerContext context){
        require(context.level().getServer().isSameThread(),"Server thread required for splicer planning");
        if(context.splicer().getConnectedAddons().stream().noneMatch(p->context.level().getBlockEntity(p) instanceof AOGridAddonBlockEntity))return Optional.empty();
        return new MachineAddonSplicerBehavior().findOperation(context).map(operation->{
            require(operation.getClass().getName().equals(NATIVE_OPERATION),"Unexpected native machine-addon operation");
            return new Operation(context,operation);
        });
    }
    public static boolean isConsuming(Object controller){return ACTIVE.get().containsKey(controller);}
    /** Identity-scoped and nesting-safe; exposed for isolated execution/exception verification. */
    public static <T> T withConsumption(Object controller,Runnable before,Supplier<T> operation){
        Objects.requireNonNull(controller);var active=ACTIVE.get();Integer previous=active.get(controller);active.put(controller,previous==null?1:previous+1);
        try{before.run();return operation.get();}finally{if(previous==null)active.remove(controller);else active.put(controller,previous);if(active.isEmpty())ACTIVE.remove();}
    }
    /** One deferred block return; mark before emission so a failing emitter is never retried. */
    public static final class DeferredDrop {
        private final BooleanSupplier removed;
        private final Runnable release;
        private boolean drained;
        public DeferredDrop(BooleanSupplier removed,Runnable release){this.removed=Objects.requireNonNull(removed);this.release=Objects.requireNonNull(release);}
        private void releaseIfRemoved(){if(!drained&&removed.getAsBoolean()){drained=true;release.run();}}
    }
    /** Release only committed removals, including partial native failure, while preserving its primary exception. */
    public static <T> T executeDeferred(Object controller,List<DeferredDrop> returns,Supplier<T> operation){
        var pending=List.copyOf(returns);
        return withConsumption(controller,()->{},()->{
            Throwable primary=null;
            try{return operation.get();}catch(RuntimeException|Error failure){primary=failure;throw failure;}
            finally{
                Throwable releaseFailure=null;
                for(var drop:pending)try{drop.releaseIfRemoved();}catch(RuntimeException|Error failure){
                    if(primary!=null){if(primary!=failure)primary.addSuppressed(failure);}
                    else if(releaseFailure==null)releaseFailure=failure;else if(releaseFailure!=failure)releaseFailure.addSuppressed(failure);
                }
                if(primary==null&&releaseFailure!=null){if(releaseFailure instanceof RuntimeException failure)throw failure;throw (Error)releaseFailure;}
            }
        });
    }
    private static void releaseDrops(ServerLevel level,BlockPos pos,BlockState state,BlockEntity addon,List<ItemStack> stacks){
        // The public NeoForge hook retains BlockDropsEvent cancellation/modification,
        // spawnAfterBreak and experience handling. Never bypass it with direct spawns.
        var entities=new ArrayList<ItemEntity>();
        if(level.getGameRules().get(GameRules.BLOCK_DROPS)&&!level.restoringBlockSnapshots){
            for(var stack:stacks)if(!stack.isEmpty()){
                var random=level.getRandom();
                var entity=new ItemEntity(level,pos.getX()+0.5+Mth.nextDouble(random,-0.25,0.25),
                    pos.getY()+0.5+Mth.nextDouble(random,-0.25,0.25)-EntityType.ITEM.getHeight()/2.0,
                    pos.getZ()+0.5+Mth.nextDouble(random,-0.25,0.25),stack);
                entity.setDefaultPickUpDelay();entities.add(entity);
            }
        }
        CommonHooks.handleBlockDrops(level,pos,state,addon,entities,null,ItemStack.EMPTY);
    }
    public record Operation(SplicerContext context,SplicerOperation delegate) implements SplicerOperation {
        @Override public List<Component> getTooltip(){return delegate.getTooltip();}
        @Override public ItemStack getPreviewResult(){return delegate.getPreviewResult();}
        @Override public long getEnergyCost(){return delegate.getEnergyCost();}
        @Override public Optional<Component> getBlockingReason(){return delegate.getBlockingReason();}
        @Override public List<BlockPos> getAffectedPositions(){return delegate.getAffectedPositions();}
        @Override public ItemStack execute(ServerLevel level){
            require(level==context.level()&&level.getServer().isSameThread(),"Exact planning world and server thread required");
            // Capture loot without spawning. Native preRemoveSideEffects remains
            // responsible for contents/upgrades. Block items are emitted only after
            // their exact original addon disappeared and the native AIR write stuck.
            // A partial native failure never returns items for blocks still present.
            var addons=new LinkedHashMap<MEAddonBlockEntity,BlockState>();
            var returns=new ArrayList<DeferredDrop>();
            var seenPositions=new HashSet<BlockPos>();
            for(var pos:List.copyOf(delegate.getAffectedPositions()))if(level.getBlockEntity(pos) instanceof MEAddonBlockEntity addon){
                if(!seenPositions.add(pos))continue;
                var state=level.getBlockState(pos);addons.put(addon,state);
                var drops=Block.getDrops(state,level,pos,addon).stream().map(ItemStack::copy).toList();
                returns.add(new DeferredDrop(()->level.getBlockEntity(pos)!=addon&&level.getBlockState(pos).isAir(),
                    ()->releaseDrops(level,pos,state,addon,drops)));
            }
            for(var snapshot:addons.entrySet()){var addon=snapshot.getKey();require(level.getBlockEntity(addon.getBlockPos())==addon&&level.getBlockState(addon.getBlockPos()).equals(snapshot.getValue()),"ME addon changed during splicer planning");}
            return executeDeferred(context.splicer(),returns,()->delegate.execute(level));
        }
    }
    private static void require(boolean ok,String message){if(!ok)throw new IllegalStateException("ReForging Applied Oritech Splicer API: "+message);}
}
