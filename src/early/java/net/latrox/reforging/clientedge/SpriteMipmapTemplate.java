package net.latrox.reforging.clientedge;

import java.util.Optional;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.resources.metadata.animation.AnimationMetadataSection;

/** Exact current sprite IDs and dimensions, generated from reviewed atlas input bytes. */
public final class SpriteMipmapTemplate {
    public static NativeImage adjust(String sprite, NativeImage image, Optional<AnimationMetadataSection> animation) {
        if (image.format() != NativeImage.Format.RGBA) return image;
        boolean knownFan = "mobflowutilities:block/fan_powered".equals(sprite);
        if (knownFan) {
            if (animation.isEmpty()) return image;
            AnimationMetadataSection metadata = animation.get();
            if (metadata.frames().isPresent() || metadata.frameWidth().isPresent()
                    || metadata.frameHeight().isPresent() || metadata.defaultFrameTime() != 2
                    || metadata.interpolatedFrames()) return image;
        } else if (animation.isPresent()) {
            return image;
        }
        int expectedWidth;
        int expectedHeight;
        int factor;
        switch (sprite) {
            case "advanced_ae:part/throughput_monitor_down" -> { expectedWidth = 5; expectedHeight = 5; factor = 16; }
            case "advanced_ae:part/throughput_monitor_up" -> { expectedWidth = 5; expectedHeight = 5; factor = 16; }
            case "bakeries:block/meat_paste_pizza" -> { expectedWidth = 20; expectedHeight = 20; factor = 4; }
            case "bakeries:block/pizza" -> { expectedWidth = 20; expectedHeight = 20; factor = 4; }
            case "bakeries:block/sausage_pizza" -> { expectedWidth = 20; expectedHeight = 20; factor = 4; }
            case "colossal_reactors:block/reactor/controller/button" -> { expectedWidth = 2; expectedHeight = 2; factor = 8; }
            case "colossal_reactors:block/turbine/controller/button" -> { expectedWidth = 2; expectedHeight = 2; factor = 8; }
            case "drinkbeer:block/beer_mug_night_howl_kvass_paw" -> { expectedWidth = 36; expectedHeight = 36; factor = 4; }
            case "drinkbeer:block/beer_mug_night_howl_kvass_pow" -> { expectedWidth = 36; expectedHeight = 36; factor = 4; }
            case "drinkbeer:block/recipe_board_beer_mug_night_howl_kvass_paw" -> { expectedWidth = 36; expectedHeight = 36; factor = 4; }
            case "enderio:block/item_conduit_in" -> { expectedWidth = 24; expectedHeight = 24; factor = 2; }
            case "enderio:block/item_conduit_in_out_in" -> { expectedWidth = 24; expectedHeight = 24; factor = 2; }
            case "enderio:block/item_conduit_in_out_out" -> { expectedWidth = 24; expectedHeight = 24; factor = 2; }
            case "enderio:block/item_conduit_out" -> { expectedWidth = 24; expectedHeight = 24; factor = 2; }
            case "mekanism:block/overlay/energy_overlay" -> { expectedWidth = 72; expectedHeight = 72; factor = 2; }
            case "mekanism:block/overlay/fluids_overlay" -> { expectedWidth = 72; expectedHeight = 72; factor = 2; }
            case "mekanism:block/overlay/heat_overlay" -> { expectedWidth = 72; expectedHeight = 72; factor = 2; }
            case "mekanism:block/overlay/infuse_types_overlay" -> { expectedWidth = 72; expectedHeight = 72; factor = 2; }
            case "mekanism:block/overlay/items_overlay" -> { expectedWidth = 72; expectedHeight = 72; factor = 2; }
            case "mekanism:block/overlay/pigments_overlay" -> { expectedWidth = 72; expectedHeight = 72; factor = 2; }
            case "mekanism:block/overlay/slurries_overlay" -> { expectedWidth = 72; expectedHeight = 72; factor = 2; }
            case "mobflowutilities:block/fan_powered" -> { expectedWidth = 12; expectedHeight = 144; factor = 4; }
            case "productivefarming:block/crops/arugula/stage_0" -> { expectedWidth = 16; expectedHeight = 17; factor = 16; }
            case "productivefarming:block/crops/arugula/stage_1" -> { expectedWidth = 16; expectedHeight = 17; factor = 16; }
            case "productivefarming:block/crops/arugula/stage_2" -> { expectedWidth = 16; expectedHeight = 17; factor = 16; }
            case "productivefarming:block/crops/arugula/stage_3" -> { expectedWidth = 16; expectedHeight = 17; factor = 16; }
            case "productivefarming:block/crops/arugula/stage_4" -> { expectedWidth = 16; expectedHeight = 17; factor = 16; }
            case "productivefarming:block/crops/arugula/stage_5" -> { expectedWidth = 16; expectedHeight = 17; factor = 16; }
            case "productivefarming:block/crops/arugula/stage_6" -> { expectedWidth = 16; expectedHeight = 17; factor = 16; }
            case "productivefarming:block/herbs/spearmint/stage_0" -> { expectedWidth = 19; expectedHeight = 19; factor = 16; }
            case "productivefarming:block/herbs/spearmint/stage_1" -> { expectedWidth = 19; expectedHeight = 19; factor = 16; }
            case "productivefarming:block/herbs/spearmint/stage_2" -> { expectedWidth = 19; expectedHeight = 19; factor = 16; }
            case "productivefarming:block/herbs/spearmint/stage_3" -> { expectedWidth = 19; expectedHeight = 19; factor = 16; }
            case "productivefarming:block/herbs/spearmint/stage_4" -> { expectedWidth = 19; expectedHeight = 19; factor = 16; }
            default -> { return image; }
        }
        if (image.getWidth() != expectedWidth || image.getHeight() != expectedHeight) return image;
        int width = expectedWidth * factor;
        int height = expectedHeight * factor;
        NativeImage expanded = new NativeImage(image.format(), width, height, false);
        try {
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    expanded.setPixel(x, y, image.getPixel(x / factor, y / factor));
                }
            }
        } catch (RuntimeException | Error failure) {
            expanded.close();
            throw failure;
        }
        image.close();
        return expanded;
    }
}
