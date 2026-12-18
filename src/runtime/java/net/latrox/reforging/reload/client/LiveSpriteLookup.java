package net.latrox.reforging.reload.client;

import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.sprite.SpriteGetter;
import net.minecraft.client.resources.model.sprite.SpriteId;
import net.minecraft.resources.Identifier;

/** Sprite IDs contain atlas texture IDs, not AtlasManager's logical definition IDs. */
public final class LiveSpriteLookup {
    private LiveSpriteLookup() {}

    public static TextureAtlasSprite resolve(SpriteGetter liveAtlases, Identifier atlasTexture,
                                              Identifier spriteTexture) {
        return liveAtlases.get(new SpriteId(atlasTexture, spriteTexture));
    }
}
