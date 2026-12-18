package net.latrox.reforging.movingdisplays;

/** The index belongs to the provider, so its recipe-change listener owns invalidation. */
public interface CatalogIndex {
    void reforging$indexCraftingDisplays();
}
