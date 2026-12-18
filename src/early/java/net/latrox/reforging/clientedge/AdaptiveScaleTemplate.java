package net.latrox.reforging.clientedge;

/** Own pure-JDK method template. Copied into Window by the reviewed early transformer. */
final class AdaptiveScaleTemplate {
    private static int adjust(int nativeScale, int width, int height, int requested, boolean forceUnicodeEvenScale) {
        if (requested != 0) return nativeScale;
        int available = Math.max(1, Math.min(width / 512, height / 320));
        int result = Math.min(nativeScale, available);
        if (forceUnicodeEvenScale && result % 2 != 0) {
            // Preserve the native even-scale contract. Prefer the smaller even scale
            // when it fits; at tiny sizes vanilla itself requires the minimum two.
            result = result > 1 ? result - 1 : 2;
        }
        return result;
    }
}
