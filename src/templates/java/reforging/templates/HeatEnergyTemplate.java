package reforging.templates;

import mekanism.api.AutomationType;
import mekanism.common.lib.transaction.SimpleDoubleJournal;
import mekanism.generators.common.tile.TileEntityHeatGenerator;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.neoforge.transfer.transaction.TransactionContext;

/** Own MIT-licensed method template; copied into the guarded native Heat Generator. */
public final class HeatEnergyTemplate {
    // Not persisted or copied with items: unloading can lose less than one FE,
    // but cannot preserve a second output buffer or duplicate stored energy.
    private transient SimpleDoubleJournal reforging$heatEnergyRemainder;

    private void reforging$insertHeatEnergy(double generated, int maximum, TransactionContext transaction) {
        var generator = (TileEntityHeatGenerator) (Object) this;
        // The native caller is the server tick. Do not introduce client output
        // or mutate the remainder from an uninitialized/foreign invocation.
        if (!(generator.getLevel() instanceof ServerLevel) || transaction == null) {
            return;
        }
        var energy = generator.energyContainer();
        if (!Double.isFinite(generated) || generated <= 0 || maximum <= 0 || energy.getNeededAsLong() <= 0) {
            reforging$clearHeatEnergyRemainder(transaction);
            return;
        }
        if (reforging$heatEnergyRemainder == null) {
            reforging$heatEnergyRemainder = new SimpleDoubleJournal();
        }
        var remainder = reforging$heatEnergyRemainder;
        double previous = remainder.value;
        if (!Double.isFinite(previous) || previous < 0 || previous >= 1) {
            previous = 0;
        }

        // Clamp before accumulating: heat beyond the native per-tick output
        // limit is still discarded, and can never be banked for a later tick.
        double total = Math.min(generated, (double) maximum) + previous;
        int requested = (int) Math.min(total, (double) maximum);
        double next = total - requested;
        int inserted = requested == 0 ? 0 : energy.insert(requested, transaction, AutomationType.INTERNAL);
        if (inserted != requested || energy.getNeededAsLong() <= 0 || !Double.isFinite(next) || next < 0 || next >= 1) {
            // A blocked/full/rate-limited output must not charge another buffer.
            next = 0;
        }
        // Roll back the carry along with the native energy container on an
        // aborted/nested simulation transaction. A plain double would not.
        remainder.updateSnapshots(transaction);
        remainder.value = next;
    }

    private void reforging$clearHeatEnergyRemainder(TransactionContext transaction) {
        if (reforging$heatEnergyRemainder != null) {
            reforging$heatEnergyRemainder.updateSnapshots(transaction);
            reforging$heatEnergyRemainder.value = 0;
        }
    }
}
