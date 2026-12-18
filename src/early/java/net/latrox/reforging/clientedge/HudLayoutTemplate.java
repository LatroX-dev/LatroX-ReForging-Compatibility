package net.latrox.reforging.clientedge;

/** Original pack layout arithmetic, copied into the guarded Stylish game class. */
final class HudLayoutTemplate {
    private HudLayoutTemplate() {}

    static int captureBottom(int mapY, int mapSize, int nextTextY, float guiToMapScale) {
        if (!(guiToMapScale > 0.0f) || !Float.isFinite(guiToMapScale)) return 0;
        return Math.max(0, (int)Math.ceil(Math.max(mapY + mapSize, nextTextY) / (double)guiToMapScale));
    }

    /** top, usable height, columns. Keep the bottom HUD/hotbar strip free. */
    static int[] layout(int guiWidth, int guiHeight, int mapBottom, int count,
                        int widgetWidth, int widgetHeight, int preferredColumns,
                        int horizontalSpacing, int verticalSpacing) {
        int top = mapBottom > 0 ? mapBottom + 4 : 3;
        int area = Math.max(1, guiHeight - top - 28);
        int stepX = Math.max(1, widgetWidth + horizontalSpacing);
        int stepY = Math.max(1, widgetHeight + verticalSpacing);
        // At most the rightmost third: keep Jade's central region unobstructed.
        int maxColumns = Math.max(1, (guiWidth / 3 - 8) / stepX);
        int rows = Math.max(1, area / stepY);
        int neededColumns = count == 0 ? 1 : 1 + (count - 1) / rows;
        int columns = Math.max(1, Math.min(maxColumns, Math.max(preferredColumns, neededColumns)));
        return new int[]{top, area, columns};
    }
}
