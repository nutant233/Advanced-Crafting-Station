package io.github.nutant;

import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.CraftingContainer;
import net.minecraft.world.item.ItemStack;

import java.util.List;

final class Legacy {

    static ItemStack copy(ItemStack stack, int count) {
        if (stack.isEmpty()) return ItemStack.EMPTY;
        var copy = stack.copy();
        copy.setCount(count);
        return copy;
    }

    static CraftingContainer grid(AbstractContainerMenu menu, int w, int h, List<ItemStack> items) {
        var grid = new CraftingContainer(menu, w, h);
        for (int i = 0; i < items.size(); i++) grid.setItem(i, items.get(i));
        return grid;
    }
}
