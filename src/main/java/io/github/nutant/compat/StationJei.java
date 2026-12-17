package io.github.nutant.compat;

import io.github.nutant.RecipeTransfer;
import io.github.nutant.StationMenu;
import io.github.nutant.StationMod;

import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.crafting.RecipeHolder;

import mezz.jei.api.IModPlugin;
import mezz.jei.api.JeiPlugin;
import mezz.jei.api.constants.RecipeTypes;
import mezz.jei.api.gui.ingredient.IRecipeSlotsView;
import mezz.jei.api.recipe.transfer.IRecipeTransferError;
import mezz.jei.api.recipe.transfer.IRecipeTransferHandler;
import mezz.jei.api.recipe.types.IRecipeType;
import mezz.jei.api.registration.IRecipeTransferRegistration;

import java.util.Optional;

@JeiPlugin
public final class StationJei implements IModPlugin {

    @Override
    public Identifier getPluginUid() {
        return Identifier.fromNamespaceAndPath(StationMod.ID, "crafting");
    }

    @Override
    public void registerRecipeTransferHandlers(IRecipeTransferRegistration registration) {
        register(registration, RecipeTypes.CRAFTING);
        register(registration, RecipeTypes.STONECUTTING);
        register(registration, RecipeTypes.SMITHING);
    }

    private static <T extends RecipeHolder<?>> void register(IRecipeTransferRegistration registration, IRecipeType<T> type) {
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
            public IRecipeType<T> getRecipeType() {
                return type;
            }

            @Override
            public IRecipeTransferError transferRecipe(StationMenu menu, T recipe,
                                                       IRecipeSlotsView slots, Player player, boolean maxTransfer, boolean doTransfer) {
                var id = recipe.id().identifier();
                if (RecipeTransfer.typeOf(recipe.value()) == null) return helper.createInternalError();
                if (doTransfer) RecipeTransfer.send(menu, id);
                return null;
            }
        }, type);
    }
}
