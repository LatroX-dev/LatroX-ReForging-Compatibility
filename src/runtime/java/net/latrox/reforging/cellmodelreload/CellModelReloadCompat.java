package net.latrox.reforging.cellmodelreload;

import appeng.api.client.StorageCellModels;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.ItemLike;

/** Uses AE2's public lookups; never overwrites conflicting mappings or caches registry state. */
public final class CellModelReloadCompat {
    public static final String API_RESOURCE = "appeng/api/client/StorageCellModels.class";
    public static final String API_SHA256 = "f8d45bd7f32d280002ea2f151dd069df4f4230e956081d91d5a1f549effb8a7e";
    private static boolean apiVerified;
    private CellModelReloadCompat() {}
    public static void registerModel(ItemLike itemLike, Identifier model) {
        var item = Objects.requireNonNull(Objects.requireNonNull(itemLike, "itemLike").asItem(), "itemLike.asItem()");
        Objects.requireNonNull(model, "model");
        synchronized (StorageCellModels.class) {
            verifyApi();
            var current = StorageCellModels.model(item);
            var key = StorageCellModels.standaloneModel(item);
            if (current != null) {
                require(current.equals(model), "A different cell model is already registered");
                require(key != null, "Registered cell model is missing its standalone key");
                return;
            }
            require(key == null, "Standalone key exists without its cell model");
            StorageCellModels.registerModel(item, model);
            require(model.equals(StorageCellModels.model(item)) && StorageCellModels.standaloneModel(item) != null,
                "Native AE2 cell-model registration did not complete");
        }
    }
    private static void verifyApi() {
        if (apiVerified) return;
        try (var stream = CellModelReloadCompat.class.getClassLoader().getResourceAsStream(API_RESOURCE)) {
            require(stream != null && API_SHA256.equals(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(stream.readAllBytes()))),
                "Changed AE2 StorageCellModels API requires review");
            apiVerified = true;
        } catch (IOException failure) { throw new UncheckedIOException(failure); }
        catch (NoSuchAlgorithmException failure) { throw new AssertionError(failure); }
    }
    private static void require(boolean ok, String message) { if (!ok) throw new IllegalStateException("ReForging Bridge cell-model reload: " + message); }
}
