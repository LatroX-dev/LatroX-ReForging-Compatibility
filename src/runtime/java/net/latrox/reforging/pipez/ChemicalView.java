package net.latrox.reforging.pipez;

import mekanism.api.Action;
import mekanism.api.chemical.Chemical;
import mekanism.api.chemical.ChemicalResource;
import mekanism.api.chemical.ChemicalStack;
import mekanism.api.chemical.IChemicalHandler;
import net.neoforged.neoforge.transfer.ResourceHandler;
import net.neoforged.neoforge.transfer.ResourceHandlerUtil;
import net.neoforged.neoforge.transfer.transaction.Transaction;

public record ChemicalView(ResourceHandler<ChemicalResource> nativeHandler) implements IChemicalHandler {
    static ChemicalView of(ResourceHandler<ChemicalResource> handler) {
        return handler == null ? null : new ChemicalView(handler);
    }

    public static ChemicalStack stack(Chemical chemical, long amount) {
        return ChemicalResource.of(chemical).toStack(bounded(amount));
    }

    private static int bounded(long amount) {
        return (int) Math.clamp(amount, 0, Integer.MAX_VALUE);
    }

    public int getChemicalTanks() { return nativeHandler.size(); }

    public ChemicalStack getChemicalInTank(int tank) {
        return nativeHandler.getResource(tank).toStack(nativeHandler.getAmountAsInt(tank));
    }

    public long getChemicalTankCapacity(int tank) {
        return nativeHandler.getCapacityAsLong(tank, nativeHandler.getResource(tank));
    }

    public boolean isValid(int tank, ChemicalStack stack) {
        return nativeHandler.isValid(tank, ChemicalResource.of(stack));
    }

    public void setChemicalInTank(int tank, ChemicalStack stack) {
        var previous = nativeHandler.getResource(tank);
        long amount = nativeHandler.getAmountAsLong(tank);
        try (var tx = Transaction.open(Transaction.getCurrentOpenedTransaction())) {
            // The native API exposes sided insertion and extraction permissions, including for replacement.
            while (amount > 0) {
                int chunk = bounded(amount);
                if (nativeHandler.extract(tank, previous, chunk, tx) != chunk) return;
                amount -= chunk;
            }
            if (!stack.isEmpty() && nativeHandler.insert(tank, ChemicalResource.of(stack), stack.amount(), tx) != stack.amount()) return;
            tx.commit();
        }
    }

    public ChemicalStack insertChemical(int tank, ChemicalStack stack, Action action) {
        if (stack.isEmpty()) return ChemicalStack.EMPTY;
        var resource = ChemicalResource.of(stack);
        try (var tx = Transaction.open(Transaction.getCurrentOpenedTransaction())) {
            int stored = nativeHandler.insert(tank, resource, stack.amount(), tx);
            if (action.execute()) tx.commit();
            return resource.toStack(stack.amount() - stored);
        }
    }

    public ChemicalStack extractChemical(int tank, long limit, Action action) {
        var resource = nativeHandler.getResource(tank);
        if (limit <= 0 || resource.isEmpty()) return ChemicalStack.EMPTY;
        try (var tx = Transaction.open(Transaction.getCurrentOpenedTransaction())) {
            int extracted = nativeHandler.extract(tank, resource, bounded(limit), tx);
            if (action.execute()) tx.commit();
            return resource.toStack(extracted);
        }
    }

    public static ChemicalStack move(ChemicalView from, ChemicalView to, ChemicalStack request) {
        if (request.isEmpty() || from.nativeHandler == to.nativeHandler) return ChemicalStack.EMPTY;
        var resource = ChemicalResource.of(request);
        try (var tx = Transaction.open(Transaction.getCurrentOpenedTransaction())) {
            int moved = ResourceHandlerUtil.move(from.nativeHandler, to.nativeHandler, resource::equals, request.amount(), tx);
            tx.commit();
            return resource.toStack(moved);
        }
    }
}
