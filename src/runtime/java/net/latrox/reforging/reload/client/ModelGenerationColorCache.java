package net.latrox.reforging.reload.client;

import java.util.Map;
import java.util.OptionalInt;
import java.util.function.IntBinaryOperator;
import java.util.function.Supplier;

/** Render-thread confined. Only successful samples become persistent colors. */
public final class ModelGenerationColorCache {
    private Object generation;

    public int get(Object currentGeneration, String key, Map<String, Integer> colors,
                   Supplier<OptionalInt> liveSample) {
        if (currentGeneration == null) return 0xFFFFFFFF;
        if (generation != currentGeneration) {
            colors.clear();
            generation = currentGeneration;
        }
        Integer cached = colors.get(key);
        if (cached != null) return cached;
        OptionalInt sampled = liveSample.get();
        if (sampled.isEmpty()) return 0xFFFFFFFF;
        int color = sampled.getAsInt();
        colors.put(key, color);
        return color;
    }

    /** MC 26.1.2 TextureAtlasSprite.getPixelRGBA returns NativeImage.getPixel ARGB. */
    public static int averageArgb(int width, int height, IntBinaryOperator sample) {
        long red = 0, green = 0, blue = 0, count = 0;
        for (int x = 0; x < width; x++) {
            for (int y = 0; y < height; y++) {
                int argb = sample.applyAsInt(x, y);
                if ((argb >>> 24) == 0) continue;
                red += (argb >>> 16) & 255;
                green += (argb >>> 8) & 255;
                blue += argb & 255;
                count++;
            }
        }
        if (count == 0) return 0xFFFFFFFF;
        return 0xFF000000 | ((int) (red / count) << 16)
                | ((int) (green / count) << 8) | (int) (blue / count);
    }
}
