package net.latrox.reforging.traderleave;

import com.serilum.wanderingtradermayleave_common_neoforge.config.ConfigHandler;
import com.serilum.wanderingtradermayleave_common_neoforge.util.LeaveUtil;
import net.latrox.reforging.traderleave.mixin.MerchantMenuAccess;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Leashable;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.equine.TraderLlama;
import net.minecraft.world.entity.npc.wanderingtrader.WanderingTrader;
import net.minecraft.world.inventory.MerchantMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.trading.Merchant;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent;
import net.neoforged.neoforge.event.entity.player.PlayerContainerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

/** Authorizes the one server-side trade, then lets the original mod perform its configured effects. */
public final class TraderLeaveGuard {
    public interface BoundEffects {}

    private static final Map<LivingEntity, Departure> pending = new IdentityHashMap<>();
    private static final Map<WanderingTrader, InstantLeave> instant = new WeakHashMap<>();
    private static final ThreadLocal<Departure> starting = new ThreadLocal<>();
    private static boolean listening;
    private record InstantLeave(int delay, int tick) {}
    private record LlamaEffect(TraderLlama llama, Leashable.LeashData lead, Runnable effect) {}

    private TraderLeaveGuard() {}

    static boolean eligibleMerchant(Entity entity) {
        return entity instanceof LivingEntity && entity instanceof Merchant && LeaveUtil.mayLeave(entity);
    }

    public static int requestId(MerchantMenu menu, Entity merchant) {
        // Keep the original four-byte wire format. Vanilla container IDs cycle through 1..100.
        return ~(((merchant.getId() & 0xffffff) << 7) | (menu.containerId & 0x7f));
    }

    public static void request(ServerPlayer sender, int argument) {
        ServerLevel level = sender.level();
        if (!level.getServer().isSameThread()) {
            level.getServer().execute(() -> request(sender, argument));
            return;
        }
        if (!sender.isAlive() || sender.isRemoved() || sender.isSpectator()
                || level.getServer().getPlayerList().getPlayer(sender.getUUID()) != sender
                || sender.containerMenu.getClass() != MerchantMenu.class
                || !(sender.containerMenu instanceof MerchantMenuAccess access)) return;
        Merchant merchant = access.reforging$getLeaveMerchant();
        if (!(merchant instanceof LivingEntity trader) || !eligibleMerchant(trader) || merchant.getTradingPlayer() != sender
                || !trader.isAlive() || trader.isRemoved() || trader.level() != level
                || level.getEntity(trader.getId()) != trader || sender.distanceToSqr(trader) > 100.0
                || !sender.containerMenu.stillValid(sender) || !BoundEffects.class.isAssignableFrom(LeaveUtil.class)) return;
        MerchantMenu menu = (MerchantMenu) sender.containerMenu;
        if (argument < 0 ? argument != requestId(menu, trader) : argument != trader.getId()) return;
        if (menu.containerId < 1 || menu.containerId > 100) return;

        // The native animation equips its own potion. Do not overwrite equipment supplied by a player/mod.
        boolean animated = ConfigHandler.drinkInvisibilityPotionToLeave;
        if (animated && (trader.isUsingItem() || !trader.getMainHandItem().isEmpty())) return;
        installListeners();
        if (pending.containsKey(trader)) return;
        Departure departure = new Departure(level, trader, merchant);
        if (animated) pending.put(trader, departure);
        else if (trader instanceof WanderingTrader wandering)
            instant.put(wandering, new InstantLeave(wandering.getDespawnDelay(), wandering.tickCount));
        starting.set(departure);
        try {
            if (trader instanceof WanderingTrader wandering && ConfigHandler.despawnTraderLlamasToo) {
                for (Leashable attached : Leashable.leashableLeashedTo(wandering)) {
                    if (attached instanceof TraderLlama llama && eligibleLlama(llama, wandering))
                        LeaveUtil.makeTraderLlamaLeave(sender, llama);
                }
            }
            LeaveUtil.makeLeave(sender, trader);
        } finally {
            starting.remove();
            if (animated && departure.traderEffect == null) departure.cancel();
        }
    }

    private static synchronized void installListeners() {
        if (listening) return;
        NeoForge.EVENT_BUS.addListener(TraderLeaveGuard::opened);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, false, TraderLeaveGuard::finishedUsing);
        NeoForge.EVENT_BUS.addListener(TraderLeaveGuard::stopped);
        listening = true;
    }

    private static boolean eligibleLlama(TraderLlama llama, WanderingTrader trader) {
        return llama.level() == trader.level() && llama.isAlive() && !llama.isRemoved()
                && llama.getLeashHolder() == trader && !llama.isTamed() && !llama.hasChest() && !llama.isVehicle();
    }

    private static void opened(PlayerContainerEvent.Open event) {
        if (!(event.getEntity() instanceof ServerPlayer) || !(event.getContainer() instanceof MerchantMenuAccess access)
                || !(access.reforging$getLeaveMerchant() instanceof LivingEntity trader)) return;
        Departure active = pending.get(trader);
        if (active != null) active.cancel(); // Even if this new menu has already closed by the delayed callback.
        if (trader instanceof WanderingTrader wandering) {
            InstantLeave justLeft = instant.remove(wandering);
            if (justLeft != null && wandering.tickCount - justLeft.tick <= 1 && wandering.getDespawnDelay() == 1)
                wandering.setDespawnDelay(justLeft.delay);
        }
    }

    private static void stopped(ServerStoppedEvent event) {
        pending.values().removeIf(p -> p.level.getServer() == event.getServer());
        instant.keySet().removeIf(t -> t.level() instanceof ServerLevel level && level.getServer() == event.getServer());
    }

    /** Only the trader's two vanilla drink goals consult this during their normal server AI tick. */
    public static boolean isDepartureDrinkPending(WanderingTrader trader) {
        return trader.level() instanceof ServerLevel level && level.getServer().isSameThread()
                && pending.containsKey(trader);
    }

    public static ItemStack rememberDrink(ItemStack stack) {
        Departure active = starting.get();
        if (active != null) active.drink = stack;
        return stack;
    }

    private static void finishedUsing(LivingEntityUseItemEvent.Finish event) {
        LivingEntity trader = event.getEntity();
        if (!(trader.level() instanceof ServerLevel)) return;
        Departure active = pending.get(trader);
        if (active != null && active.drink != null && trader.getUseItem() == active.drink
                && ItemStack.matches(event.getResultStack(), new ItemStack(Items.GLASS_BOTTLE)))
            active.bottle = event.getResultStack();
    }

    /** Wrap just the original 40-tick native tasks created by this request. */
    public static Runnable bindCompletion(Runnable original, Entity entity) {
        Departure active = starting.get();
        if (active == null) return original;
        if (entity == active.trader) active.traderEffect = original;
        else if (entity instanceof TraderLlama llama && active.trader instanceof WanderingTrader wandering
                && eligibleLlama(llama, wandering))
            active.llamas.add(new LlamaEffect(llama, llama.getLeashData(), original));
        // Original mod can enqueue callbacks for several llamas and the trader. Finish once, llamas first,
        // regardless of scheduler ordering, so the trader is still present while each leash is checked.
        return active::finish;
    }

    private static final class Departure {
        final ServerLevel level;
        final LivingEntity trader;
        final Merchant merchant;
        final List<LlamaEffect> llamas = new ArrayList<>();
        Runnable traderEffect;
        ItemStack drink;
        ItemStack bottle;

        Departure(ServerLevel level, LivingEntity trader, Merchant merchant) {
            this.level = level;
            this.trader = trader;
            this.merchant = merchant;
        }

        void cancel() {
            if (!pending.remove(trader, this)) return;
            // Only clean up the exact stack installed by this animation or its observed vanilla remainder.
            ItemStack held = trader.getMainHandItem();
            if (!held.isEmpty() && (held == drink || held == bottle)) {
                if (trader.getUseItem() == held) trader.stopUsingItem();
                trader.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
            }
        }

        void finish() {
            if (pending.get(trader) != this) return;
            ItemStack held = trader.getMainHandItem();
            if (traderEffect == null || !trader.isAlive() || trader.isRemoved() || trader.level() != level
                    || level.getEntity(trader.getId()) != trader || merchant.getTradingPlayer() != null
                    || !eligibleMerchant(trader)
                    || (!held.isEmpty() && held != drink && held != bottle)) {
                cancel();
                return;
            }
            pending.remove(trader);
            if (trader instanceof WanderingTrader wandering && ConfigHandler.despawnTraderLlamasToo) {
                for (LlamaEffect entry : llamas) {
                    if (eligibleLlama(entry.llama, wandering) && level.getEntity(entry.llama.getId()) == entry.llama
                            && entry.llama.getLeashData() == entry.lead) entry.effect.run();
                }
            }
            traderEffect.run();
        }
    }
}
