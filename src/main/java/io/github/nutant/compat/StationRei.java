package io.github.nutant.compat;

import io.github.nutant.RecipeTransfer;
import io.github.nutant.StationMenu;

import me.shedaniel.rei.api.client.plugins.REIClientPlugin;
import me.shedaniel.rei.api.client.registry.transfer.TransferHandler.Result;
import me.shedaniel.rei.api.client.registry.transfer.TransferHandlerRegistry;
import me.shedaniel.rei.forge.REIPluginClient;

@REIPluginClient
public final class StationRei implements REIClientPlugin {

    @Override
    public void registerTransferHandlers(TransferHandlerRegistry registry) {
        registry.register(context -> {
            if (!(context.getMenu() instanceof StationMenu menu)) return Result.createNotApplicable();
            var id = context.getDisplay().getDisplayLocation().orElse(null);
            if (!ViewerRecipes.supported(id)) return Result.createNotApplicable();
            if (context.isActuallyCrafting()) RecipeTransfer.send(menu, id);
            return Result.createSuccessful().blocksFurtherHandling();
        });
    }
}
