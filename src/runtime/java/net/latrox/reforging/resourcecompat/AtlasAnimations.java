package net.latrox.reforging.resourcecompat;

import com.mojang.blaze3d.platform.NativeImage;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.client.renderer.texture.SpriteContents;
import net.minecraft.client.renderer.texture.atlas.SpriteResourceLoader;
import net.minecraft.client.resources.metadata.animation.AnimationFrame;
import net.minecraft.client.resources.metadata.animation.AnimationMetadataSection;
import net.minecraft.client.resources.metadata.animation.FrameSize;
import net.minecraft.client.resources.metadata.texture.TextureMetadataSection;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.metadata.MetadataSectionType;
import net.neoforged.neoforge.client.textures.SpriteContentsConstructor;

/** Pack only the frames actually referenced by nine verified single-column animation sheets. */
public final class AtlasAnimations {
    private static final Identifier WATER = Identifier.parse("terrariums:block/water_flow_speed3");
    private static final Map<Identifier, String> VERIFIED = Map.of(
            WATER, "a2c76028e4e5e587d991c93afdc2de1e5b39f6d9fbe68c5d2c8d4a6317603844",
            Identifier.parse("enderio:block/alloy_smelter_front_active"),
            "5e0d5a04a47f184708dc285b156de411d0b5c2920e23e16df9444a04abb2542b",
            Identifier.parse("infinity_nexus_mod:item/infinity_boots"),
            "5d9b56c963a2a5da0fe66b3732ab96b6bf6020a4b21bb400e6066e4025c5b444",
            Identifier.parse("infinity_nexus_mod:item/infinity_chestplate"),
            "a53c6ac113275da1125aa57d2d928eabbb7187f9bd576dfdf2e53e902bbc4e87",
            Identifier.parse("infinity_nexus_mod:item/infinity_helmet"),
            "8629ff4eeaecfd822889e0c6e65973ba8c7056d6e1d1ccf1aafcbeef58a283cb",
            Identifier.parse("infinity_nexus_mod:item/infinity_leggings"),
            "06d725a015b6b4a2220c81750bac55a8731dc0a542d519ae94a114b24ba634b1",
            Identifier.parse("justdirethings:item/creaturecatcher_side_animation"),
            "700f81cf251ebfdfd3044e6c443917ab373e6af8be15445d2f0b4371407df3b5",
            Identifier.parse("justdirethings:item/creaturecatcher_top_animation"),
            "42ec63b87538fe1cbe61b581d7bcae5ba20e34f2e4ee5c7f38e5c5db5caca499",
            Identifier.parse("powah:item/charged_snowball"),
            "22933364698d3414af372dfd7e8f742ac2bfbd93795728061d21923e80ebf097");

    private AtlasAnimations() {}

    public static SpriteResourceLoader wrap(SpriteResourceLoader loader) {
        return (name, resource, factory) -> {
            String digest = VERIFIED.get(name);
            if (digest == null || !(WATER.equals(name)
                    ? resource.sourcePackId().equals("vanilla") && verifiedWater(factory.getClass().getNestHost())
                    : resource.sourcePackId().equals("mod/" + name.getNamespace()))) {
                return loader.loadSprite(name, resource, factory);
            }
            return loader.loadSprite(name, resource, (id, size, image, animation, extra, texture) ->
                    compact(factory, digest, id, size, image, animation, extra, texture));
        };
    }

    // Only the verified Terrariums 4.2.0 loader and speed table play the vanilla flow strip at double speed.
    static boolean verifiedWater(Class<?> source) {
        return source.getName().equals("com.itsfadedmaybe.terrariums.client.render.WaterSpeeds")
                && matches(source, "WaterSpeeds.class",
                        "bed7081f34ef02855b2ac8748a861c5cd9658fc51f42d98e5e9c36ec323fb2a0")
                && matches(source, "/com/itsfadedmaybe/terrariums/world/ShapedWater.class",
                        "c9a1cc2bbbcec4596d812c6352b7cd19e5be4cc25ae255887e971946f2ffafe7");
    }

    private static boolean matches(Class<?> source, String path, String expected) {
        try (var in = source.getResourceAsStream(path)) {
            return in != null && expected.equals(sha256(in.readNBytes(65536)));
        } catch (IOException unavailable) {
            return false;
        }
    }

    private static SpriteContents compact(SpriteContentsConstructor factory, String digest, Identifier id,
            FrameSize size, NativeImage image, Optional<AnimationMetadataSection> animation,
            List<MetadataSectionType.WithValue<?>> extra, Optional<TextureMetadataSection> texture) {
        var section = animation.orElse(null);
        boolean water = WATER.equals(id);
        int side = water ? 32 : 16;
        if (section == null || texture.isPresent() || section.frameWidth().isPresent()
                || section.frameHeight().isPresent() || image.format() != NativeImage.Format.RGBA
                || size.width() != side || size.height() != side || image.getWidth() != side
                || image.getHeight() % side != 0 || (water ? image.getHeight() != 1024 : image.getHeight() > 320)) {
            return factory.create(id, size, image, animation, extra, texture);
        }
        if (water && section.frames().isEmpty() && section.defaultFrameTime() == 1 && !section.interpolatedFrames()) {
            // The speed-3 factory samples every second tick. Keep those exact ticks on a half-height sheet.
            var flow = new ArrayList<AnimationFrame>();
            for (int i = 0; i < 32; i += 2) flow.add(new AnimationFrame(i, Optional.of(2)));
            section = new AnimationMetadataSection(Optional.of(flow), Optional.empty(), Optional.empty(), 1, false);
        } else if (water || section.frames().isEmpty()) {
            return factory.create(id, size, image, animation, extra, texture);
        }
        if (section.frames().get().size() > 1024 || !digest.equals(digest(image, section))) {
            return factory.create(id, size, image, animation, extra, texture);
        }

        // Translate indices in ascending sheet order. Repetitions, durations and interpolation stay intact.
        var frames = section.frames().orElseThrow();
        int[] remap = new int[image.getHeight() / side];
        for (var frame : frames) remap[frame.index()] = 1;
        int count = 0;
        for (int i = 0; i < remap.length; i++) remap[i] = remap[i] == 0 ? -1 : count++;
        var packed = new NativeImage(side, side * count, false);
        try {
            for (int i = 0; i < remap.length; i++) {
                if (remap[i] >= 0) image.copyRect(packed, 0, i * side, 0, remap[i] * side, side, side, false, false);
            }
            var steps = frames.stream().map(f -> new AnimationFrame(remap[f.index()], f.time())).toList();
            var updated = new AnimationMetadataSection(Optional.of(steps), section.frameWidth(), section.frameHeight(),
                    section.defaultFrameTime(), section.interpolatedFrames());
            var metadata = new ArrayList<>(extra);
            metadata.replaceAll(m -> m.type() == AnimationMetadataSection.TYPE
                    ? new MetadataSectionType.WithValue<>(AnimationMetadataSection.TYPE, updated) : m);
            return factory.create(id, size, packed, Optional.of(updated), List.copyOf(metadata), texture);
        } catch (RuntimeException | Error failure) {
            packed.close();
            throw failure;
        } finally {
            image.close();
        }
    }

    // The fingerprint covers the complete decoded pixels and the effective animation, including explicit frame times.
    static String digest(NativeImage image, AnimationMetadataSection section) {
        var frames = section.frames().orElseThrow();
        int[] pixels = image.getPixelsABGR();
        var data = ByteBuffer.allocate(Integer.BYTES * (3 + pixels.length + 2 * frames.size()));
        data.putInt(image.getHeight()).putInt(section.defaultFrameTime()).putInt(section.interpolatedFrames() ? 1 : 0);
        for (int pixel : pixels) data.putInt(pixel);
        for (var frame : frames) data.putInt(frame.index()).putInt(frame.time().orElse(0));
        return sha256(data.array());
    }

    private static String sha256(byte[] input) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(input));
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }
}
