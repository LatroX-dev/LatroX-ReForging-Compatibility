package net.latrox.reforging.selling_quality;

import com.wdiscute.sellingbin.processors.SBProcessors;
import net.neoforged.fml.common.Mod;

/** Restores the optional processor omitted from Selling Bin's26.1 port. */
@Mod("reforging_selling_quality")
public final class SellingQualityCompat {
    public SellingQualityCompat() {
        // All mod constructors run before registry events. The required AFTER
        // dependency ensures Selling Bin has attached its DeferredRegister first.
        // Use its existing public extension point and reserved compatibility field.
        if (SBProcessors.QUALITY_FOODS_PROCESSOR == null) {
            SBProcessors.QUALITY_FOODS_PROCESSOR = SBProcessors.register(
                    "quality_foods_processor", QualityFoodsProcessor::new);
        }
    }
}
