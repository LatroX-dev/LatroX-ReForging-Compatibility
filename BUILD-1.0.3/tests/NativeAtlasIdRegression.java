import java.lang.reflect.*;
import java.util.*;
import sun.misc.Unsafe;
import net.minecraft.client.resources.model.sprite.SpriteGetter;
import net.minecraft.client.resources.model.sprite.SpriteId;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.resources.Identifier;
import net.latrox.reforging.reload.client.LiveSpriteLookup;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;

/** A native map fixture, with no graphics context or texture upload required. */
public final class NativeAtlasIdRegression {
    private static int passed;
    private static void check(boolean ok, String why) {
        if (!ok) throw new AssertionError(why);
        passed++;
    }
    private static void field(Object target, String name, Object value) throws Exception {
        Field field = target.getClass().getDeclaredField(name); field.setAccessible(true); field.set(target, value);
    }
    private static final class NativeAtlasFixtureLoader extends ClassLoader {
        NativeAtlasFixtureLoader() { super(NativeAtlasIdRegression.class.getClassLoader()); }
        @Override protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            String atlas = "net.minecraft.client.resources.model.sprite.AtlasManager";
            if (!name.equals(atlas) && !name.startsWith(atlas + "$")) return super.loadClass(name, resolve);
            synchronized (getClassLoadingLock(name)) {
                var existing = findLoadedClass(name);
                if (existing != null) return existing;
                try (var in = getParent().getResourceAsStream(name.replace('.', '/') + ".class")) {
                    byte[] bytes = in.readAllBytes();
                    if (name.equals(atlas)) {
                        var node = new ClassNode(); new ClassReader(bytes).accept(node, 0);
                        // This isolated fixture does not bootstrap Minecraft's global registries.
                        // All native constructors, fields and lookup methods are retained verbatim.
                        node.methods.removeIf(m -> m.name.equals("<clinit>"));
                        var writer = new ClassWriter(0); node.accept(writer); bytes = writer.toByteArray();
                    }
                    var result = defineClass(name, bytes, 0, bytes.length);
                    if (resolve) resolveClass(result);
                    return result;
                } catch (java.io.IOException failure) { throw new ClassNotFoundException(name, failure); }
            }
        }
    }
    public static void main(String[] args) throws Exception {
        Field f = Unsafe.class.getDeclaredField("theUnsafe"); f.setAccessible(true);
        Unsafe unsafe = (Unsafe)f.get(null);
        var atlasType = new NativeAtlasFixtureLoader().loadClass("net.minecraft.client.resources.model.sprite.AtlasManager");
        Object manager = unsafe.allocateInstance(atlasType);
        var live = (TextureAtlasSprite)unsafe.allocateInstance(TextureAtlasSprite.class);
        var replacement = (TextureAtlasSprite)unsafe.allocateInstance(TextureAtlasSprite.class);
        var textureId = Identifier.parse("minecraft:textures/atlas/blocks.png");
        var logicalId = Identifier.parse("minecraft:blocks");
        var leafId = Identifier.parse("minecraft:block/oak_leaves");
        var sprites = new HashMap<SpriteId,TextureAtlasSprite>();
        sprites.put(new SpriteId(textureId, leafId), live);
        field(manager,"spriteLookup",sprites);
        var atlas = (TextureAtlas)unsafe.allocateInstance(TextureAtlas.class);
        var missing = (TextureAtlasSprite)unsafe.allocateInstance(TextureAtlasSprite.class);
        field(atlas,"missingSprite",missing);
        var entryType = atlasType.getClassLoader().loadClass(atlasType.getName()+"$AtlasEntry");
        var entryConstructor = entryType.getDeclaredConstructors()[0]; entryConstructor.setAccessible(true);
        Object entry = entryConstructor.newInstance(atlas,null);
        field(manager,"atlasById",new HashMap<>(Map.of(logicalId,entry)));
        field(manager,"atlasByTexture",new HashMap<>(Map.of(textureId,entry)));
        check(!textureId.equals(logicalId), "Fixture must distinguish native texture and logical IDs");
        try { atlasType.getMethod("getAtlasOrThrow", Identifier.class).invoke(manager,textureId);
            throw new AssertionError("Old wrong-ID API unexpectedly succeeded"); }
        catch (InvocationTargetException expected) {
            check(expected.getCause() instanceof IllegalArgumentException
                    && expected.getCause().getMessage().contains("Invalid atlas id"), "Old API failure was reproduced");
        }
        check(atlasType.getMethod("getAtlasOrThrow",Identifier.class).invoke(manager,logicalId)==atlas,
                "Native logical-ID map really contains the same atlas, under a different key");
        check(LiveSpriteLookup.resolve((SpriteGetter)manager,textureId,leafId)==live,
                "Native SpriteGetter lookup must accept model sprite's atlas texture ID");
        sprites.put(new SpriteId(textureId,leafId),replacement);
        check(LiveSpriteLookup.resolve((SpriteGetter)manager,textureId,leafId)==replacement,
                "Every lookup must follow the current live sprite map after reload");
        var modAtlas=Identifier.parse("nautec:textures/atlas/custom_materials.png");
        var modLeaf=Identifier.parse("nautec:block/custom_leaves");
        sprites.put(new SpriteId(modAtlas,modLeaf),live);
        check(LiveSpriteLookup.resolve((SpriteGetter)manager,modAtlas,modLeaf)==live,
                "Modded atlas paths must be passed through without hardcoded rewrites");
        check(LiveSpriteLookup.resolve((SpriteGetter)manager,textureId,
                Identifier.parse("minecraft:block/removed_leaf"))==missing,
                "Native missing-sprite fallback must resolve atlasByTexture using the texture ID");
        System.out.println("PASS "+passed+" native AtlasManager ID/map regression checks");
    }
}
