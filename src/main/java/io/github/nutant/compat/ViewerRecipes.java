package io.github.nutant.compat;

import io.github.nutant.RecipeTransfer;

import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;

final class ViewerRecipes {

    private ViewerRecipes() {}

    // Ignore synthetic viewer displays without a real, transferable crafting recipe.
    static boolean supported(ResourceLocation id) {
        var level = Minecraft.getInstance().level;
        if (id == null || level == null) return false;
        var recipe = level.getRecipeManager().byKey(id).orElse(null);
        return recipe != null && RecipeTransfer.typeOf(recipe.value()) != null;
    }
}
