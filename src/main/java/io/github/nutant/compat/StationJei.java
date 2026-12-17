package io.github.nutant.compat;

import io.github.nutant.RecipeTransfer;
import io.github.nutant.StationMenu;
import io.github.nutant.StationMod;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.crafting.Recipe;

import mezz.jei.api.IModPlugin;
import mezz.jei.api.JeiPlugin;
import mezz.jei.api.constants.RecipeTypes;
import mezz.jei.api.gui.ingredient.IRecipeSlotsView;
import mezz.jei.api.recipe.RecipeType;
import mezz.jei.api.recipe.transfer.IRecipeTransferError;
import mezz.jei.api.recipe.transfer.IRecipeTransferHandler;
import mezz.jei.api.registration.IRecipeTransferRegistration;

import java.util.Optional;

@JeiPlugin
public final class StationJei implements IModPlugin {

    @Override
    public ResourceLocation getPluginUid() {
        return new ResourceLocation(StationMod.ID, "crafting");
    }

    @Override
    public void registerRecipeTransferHandlers(IRecipeTransferRegistration registration) {
        register(registration, RecipeTypes.CRAFTING);
        register(registration, RecipeTypes.STONECUTTING);
        register(registration, RecipeTypes.SMITHING);
    }

    private static <T extends Recipe<?>> void register(IRecipeTransferRegistration registration, RecipeType<T> type) {
        var helper = registration.getTransferHelper();
        registration.addRecipeTransferHandler(new IRecipeTransferHandler<StationMenu, T>() {

            @Override
            public Class<StationMenu> getContainerClass() {
                return StationMenu.class;
            }

            @Override
            public Optional<MenuType<StationMenu>> getMenuType() {
                return Optional.of(StationMod.MENU.get());
            }

            @Override
            @SuppressWarnings("unchecked")
            public Class<T> getRecipeClass() {
                return (Class<T>) type.getRecipeClass();
            }

            @Override
            public IRecipeTransferError transferRecipe(StationMenu menu, T recipe,
                                                       IRecipeSlotsView slots, Player player, boolean maxTransfer, boolean doTransfer) {
                var id = recipe.getId();
                if (!ViewerRecipes.supported(id)) return helper.createInternalError();
                if (doTransfer) RecipeTransfer.send(menu, id);
                return null;
            }
        }, type);
    }
}
