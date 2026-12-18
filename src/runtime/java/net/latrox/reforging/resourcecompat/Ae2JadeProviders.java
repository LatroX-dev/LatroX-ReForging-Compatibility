package net.latrox.reforging.resourcecompat;

import java.util.HashMap;
import java.util.Map;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import snownee.jade.api.BlockAccessor;
import snownee.jade.api.IServerDataProvider;

/** One instance per AE2 common registration. Jade indexes each UID once across block classes. */
public final class Ae2JadeProviders {
    private static final String ADAPTER = "appeng.integration.modules.jade.ServerDataProviderAdapter";
    private static final String AE_BASE = "appeng.blockentity.AEBaseBlockEntity";
    private static final String FLUIX_POOL = "appliedbotanicalmachinery.block.FluixPoolBlockEntity";
    private final Map<Identifier, Shared> byId = new HashMap<>();

    public IServerDataProvider<BlockAccessor> bind(IServerDataProvider<BlockAccessor> adapter, Class<?> host) {
        if (!adapter.getClass().getName().equals(ADAPTER)
                || !(host.getName().equals(AE_BASE) || host.getName().equals(FLUIX_POOL))) return adapter;
        Identifier id = adapter.getUid();
        if (!switch (id.toString()) {
            case "ae2:grid_node", "ae2:power_storage", "ae2:debug" -> true;
            default -> false;
        }) return adapter;

        Shared shared = byId.get(id);
        if (shared == null) {
            shared = new Shared(host, adapter);
            byId.put(id, shared);
        } else if (shared.second != null || shared.firstType.getName().equals(host.getName())
                || shared.firstType.isAssignableFrom(host) || host.isAssignableFrom(shared.firstType)
                || shared.first.getDefaultPriority() != adapter.getDefaultPriority()) {
            // Let Jade detect any real duplicate or unfamiliar registration normally.
            return adapter;
        } else {
            shared.secondType = host;
            shared.second = adapter;
        }
        return shared;
    }

    /** Each original adapter casts the target to its own host class. Never swap those delegates. */
    private static final class Shared implements IServerDataProvider<BlockAccessor> {
        private final Class<?> firstType;
        private final IServerDataProvider<BlockAccessor> first;
        private Class<?> secondType;
        private IServerDataProvider<BlockAccessor> second;

        private Shared(Class<?> type, IServerDataProvider<BlockAccessor> first) {
            this.firstType = type;
            this.first = first;
        }

        @Override public Identifier getUid() { return first.getUid(); }
        @Override public int getDefaultPriority() { return first.getDefaultPriority(); }

        @Override
        public void appendServerData(CompoundTag data, BlockAccessor accessor) {
            var entity = accessor.getBlockEntity();
            if (firstType.isInstance(entity)) {
                first.appendServerData(data, accessor);
            } else if (second != null && secondType.isInstance(entity)) {
                second.appendServerData(data, accessor);
            }
        }
    }
}
