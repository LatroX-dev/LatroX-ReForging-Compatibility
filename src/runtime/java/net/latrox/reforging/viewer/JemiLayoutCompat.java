package net.latrox.reforging.viewer;

import mezz.jei.api.gui.builder.IRecipeLayoutBuilder;
import mezz.jei.api.recipe.IFocusGroup;
import mezz.jei.api.recipe.category.IRecipeCategory;
import net.minecraft.client.Minecraft;

/** Only the two observed categories bake font glyphs during setRecipe. */
public final class JemiLayoutCompat {
    private JemiLayoutCompat() {}

    public static boolean needsRenderThread(String className) {
        return className.equals("com.yanny.ali.jei.compatibility.jei.JeiTradeLoot")
            || className.equals("com.klikli_dev.occultism.integration.jei.impl.recipes.RitualRecipeCategory");
    }

    @SuppressWarnings("unchecked")
    public static void setRecipe(IRecipeCategory<?> rawCategory, IRecipeLayoutBuilder builder, Object recipe, IFocusGroup focus) {
        IRecipeCategory<Object> category = (IRecipeCategory<Object>) rawCategory;
        if (!needsRenderThread(category.getClass().getName())) {
            category.setRecipe(builder, recipe, focus);
            return;
        }
        Minecraft client = Minecraft.getInstance();
        RenderThreadGate.run(() -> category.setRecipe(builder, recipe, focus),
                client::isSameThread, client, 10_000L);
    }
}
