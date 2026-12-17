package io.github.nutant.compat;

import io.github.nutant.RecipeTransfer;
import io.github.nutant.StationMenu;
import io.github.nutant.StationMod;

import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;

import dev.emi.emi.api.EmiEntrypoint;
import dev.emi.emi.api.EmiPlugin;
import dev.emi.emi.api.EmiRegistry;
import dev.emi.emi.api.recipe.EmiPlayerInventory;
import dev.emi.emi.api.recipe.EmiRecipe;
import dev.emi.emi.api.recipe.handler.EmiCraftContext;
import dev.emi.emi.api.recipe.handler.EmiRecipeHandler;

@EmiEntrypoint
public final class StationEmi implements EmiPlugin, EmiRecipeHandler<StationMenu> {

    @Override
    public void register(EmiRegistry registry) {
        registry.addRecipeHandler(StationMod.MENU.get(), this);
    }

    @Override
    public EmiPlayerInventory getInventory(AbstractContainerScreen<StationMenu> screen) {
        return new EmiPlayerInventory(screen.getMinecraft().player);
    }

    @Override
    public boolean supportsRecipe(EmiRecipe recipe) {
        return ViewerRecipes.supported(recipe.getId());
    }

    @Override
    public boolean canCraft(EmiRecipe recipe, EmiCraftContext<StationMenu> context) {
        // The station only loads a pattern. Missing items must not disable transfer.
        return supportsRecipe(recipe);
    }

    @Override
    public boolean craft(EmiRecipe recipe, EmiCraftContext<StationMenu> context) {
        if (!supportsRecipe(recipe)) return false;
        var screen = context.getScreen();
        var client = screen.getMinecraft();
        if (client.screen != screen) client.setScreen(screen);
        RecipeTransfer.send(screen.getMenu(), recipe.getId());
        return true;
    }
}
