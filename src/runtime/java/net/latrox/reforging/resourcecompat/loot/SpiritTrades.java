package net.latrox.reforging.resourcecompat.loot;

import static net.latrox.reforging.resourcecompat.loot.AdditionalLootDrops.*;
import static net.latrox.reforging.resourcecompat.loot.ContextualEntries.matches;

import com.yanny.aci.api.NumberExpr;
import com.yanny.aci.tooltip.TooltipBuilder;
import com.yanny.ali.api.IDataNode;
import com.yanny.ali.api.IServerRegistry;
import com.yanny.ali.api.TradeLevel;
import com.yanny.ali.api.TradeLevelInfo;
import com.yanny.ali.plugin.common.trades.ItemsToItemsNode;
import com.yanny.ali.plugin.common.trades.TradeUtils;
import it.unimi.dsi.fastutil.ints.Int2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.trading.TradeSets;

/** Read the actual offer groups without creating a trader or selecting random offers. */
public final class SpiritTrades {
    private static final String PREFIX = "com.klikli_dev.occultism.common.entity.spirit.wonderingtrader.";
    private static final String LISTINGS = PREFIX + "WonderingTrades";
    private static final List<String> GROUPS = List.of("Hint", "Book", "Paraphernalia", "Material",
            "Inventory", "Storage", "Utility", "Infused", "Familiar", "Dye");

    private SpiritTrades() {}

    public static void register(IServerRegistry registry) {
        // A missing entity association triggers one full namespace scan. Keep the two
        // standalone resources on their gameplay paths without inventing death drops.
        String alex = "com.github.alexthe668.alexsmobs.entity.";
        if (matches("com.yanny.ali.plugin.common.EntityLootTableResolver",
                "d8bbf6ba1cf8724d639fc56ec33ed97c5eda13b5655be8128819fa8714e4a837")
                && matches(alex + "AMEntityRegistry",
                "a08bb39ee4ad6f259cd132a38bbad9356a1d7077a20ea7369cf2f187f4d3ef41")) {
            if (matches(alex + "EntityFroststalker",
                    "eafe54f65b8ee35ab513b4a068c1513b23773f68b7ba2d294d14d840c7f77f4e")) {
                registry.registerLootTableReference(Identifier.parse("alexsmobs:entities/froststalker_spikes"));
            }
            // ghost_miner is an empty legacy table. The registered Underminer has its own ID.
            if (matches(alex + "EntityUnderminer",
                    "b2048dbf36d57f9ce693c32ae4ae7a8fc8c013a88dcb0bea86c6753e0c369018")
                    && BuiltInRegistries.ENTITY_TYPE.getOptional(Identifier.parse("alexsmobs:ghost_miner")).isEmpty()) {
                registry.registerLootTableReference(Identifier.parse("alexsmobs:entities/ghost_miner"));
            }
        }
        if (!matches(PREFIX + "WonderingTraderEntity",
                "5f3e3bf0130b4f1ea12530097bee398bda5710597cef68e6a8ea368bd64c2941")
                || !matches(LISTINGS, "d53e610ae7a77aa731d56b8f2282719a55c1776df07fd735dd839133ae24ebc1")
                || !matches(LISTINGS + "$ItemTrade",
                "6b731c823ae4e527e6bca9e73f5977a1687b9130627524495a30f6a8ac3d0e0c")) return;
        try {
            var trade = load(LISTINGS + "$ItemTrade");
            var schema = new Schema(load(LISTINGS).getField("WONDERING_TRADES"), trade,
                    field(trade, "input", ItemStack.class), field(trade, "result", ItemStack.class),
                    field(trade, "maxUses", int.class), field(trade, "villagerXp", int.class));
            var merchant = Identifier.parse("occultism:wondering_trader");
            BuiltInRegistries.ENTITY_TYPE.getOptional(merchant).ifPresent(type -> {
                registry.registerTrades(merchant, type, utils -> schema.common(
                        utils.getServerLevel().enabledFeatures().contains(FeatureFlags.TRADE_REBALANCE)));
                registry.registerTrades(Identifier.parse("reforging_resource_compat:wondering_trader_spirit"),
                        type, utils -> schema.special());
            });
        } catch (ClassNotFoundException | NoSuchFieldException ignored) {
            // Different schemas retain ALI's own discovery.
        }
    }

    static int limit(int group) {
        return switch (group) {
            case 2, 5 -> 3;
            case 3, 7 -> 2;
            default -> 1;
        };
    }

    static float chance(int group) {
        // The dye test is only reached when the familiar test failed.
        return switch (group) {
            case 7 -> .8f;
            case 8 -> .5f;
            case 9 -> .25f;
            default -> 1f;
        };
    }

    static String description(int group) {
        String mode = group == 0 ? "Ordinary offers." : "Requires Third Eye, goggles or a staff.";
        String note = switch (group) {
            case 8 -> " Mutually exclusive with dye.";
            case 9 -> " Only rolled if the familiar roll failed.";
            default -> "";
        };
        return GROUPS.get(group) + ". " + mode + note;
    }

    private record Schema(Field listings, Class<?> trade, Field input, Field result, Field uses, Field xp) {
        Int2ObjectMap<TradeLevel> common(boolean rebalanced) {
            var levels = new Int2ObjectLinkedOpenHashMap<TradeLevel>();
            if (!rebalanced) {
                var hint = offers(0);
                if (hint == null) return levels;
                levels.put(1, hint);
            }
            int i = levels.size();
            levels.put(++i, new TradeLevel.OfSet(TradeSets.WANDERING_TRADER_BUYING));
            levels.put(++i, new TradeLevel.OfSet(TradeSets.WANDERING_TRADER_UNCOMMON));
            levels.put(++i, new TradeLevel.OfSet(TradeSets.WANDERING_TRADER_COMMON));
            return levels;
        }

        Int2ObjectMap<TradeLevel> special() {
            var levels = new Int2ObjectLinkedOpenHashMap<TradeLevel>();
            for (int i = 1; i < GROUPS.size(); i++) {
                var group = offers(i);
                if (group == null) return new Int2ObjectLinkedOpenHashMap<>();
                levels.put(i, group);
            }
            return levels;
        }

        private TradeLevel offers(int group) {
            Object value = ((Map<?, ?>) read(listings, null)).get((byte) group);
            if (!(value instanceof Object[] options) || options.length == 0) return null;
            List<IDataNode> nodes = new ArrayList<>();
            for (Object option : options) {
                if (option == null || option.getClass() != trade) return null;
                var source = (ItemStack) read(input, option);
                var output = (ItemStack) read(result, option);
                if (source.isEmpty() || output.isEmpty()) return null;
                // ItemTrade.getOffer creates ItemCost from item and count. The result retains its components.
                var text = TooltipBuilder.array(out -> out.add(TooltipBuilder.value(description(group)))
                        .add(TooltipBuilder.value("Max uses " + read(uses, option) + ", merchant XP " + read(xp, option))));
                nodes.add(new ItemsToItemsNode(slot(new ItemStack(source.getItem(), source.getCount()), group),
                        TradeUtils.getEmptySlotNode(), slot(output, group), text.build()));
            }
            var count = limit(group) == 1 ? NumberExpr.constant(1)
                    : NumberExpr.min(NumberExpr.uniformInt(1, limit(group)), NumberExpr.constant(nodes.size()));
            var info = new TradeLevelInfo(count, chance(group));
            return new TradeLevel.OfTrades(info, ignored -> List.copyOf(nodes));
        }

        private static IDataNode slot(ItemStack stack, int group) {
            return TradeUtils.getItemSlotNode(List.of(stack.copyWithCount(1)), NumberExpr.constant(stack.getCount()),
                    TooltipBuilder.value(description(group)).build());
        }
    }
}
