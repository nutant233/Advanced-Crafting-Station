package io.github.nutant;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.Nameable;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.items.IItemHandler;

import it.unimi.dsi.fastutil.objects.ObjectArrayList;

import java.util.List;

/** Menu-local snapshot. Only the selected storage needs item copies. */
final class StorageView {

    record Link(BlockPos pos, ItemStack icon) {}

    final List<Link> links = new ObjectArrayList<>();
    final List<ItemStack> contents = new ObjectArrayList<>();
    final BlockPos selected;
    ItemStack title = ItemStack.EMPTY;

    StorageView(BlockPos selected) {
        this.selected = selected;
    }

    void add(BlockEntity be, IItemHandler items, IFluidHandler fluids) {
        BlockPos pos = be.getBlockPos();
        var block = be.getBlockState().getBlock();
        ItemStack icon = new ItemStack(block);
        if (icon.isEmpty()) icon = new ItemStack(Items.CHEST);
        Component name = be instanceof Nameable named && named.hasCustomName() ? named.getDisplayName() : block.getName();
        icon.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME, name.copy().append(" [" + pos.toShortString() + "]"));
        links.add(new Link(pos, icon));
        if (!pos.equals(selected)) return;
        title = icon;
        if (items != null) {
            int size = Math.min(32768, items.getSlots());
            for (int i = 0; i < size; i++) {
                var stack = items.getStackInSlot(i);
                if (!stack.isEmpty()) contents.add(stack.copy());
            }
        }
        if (fluids != null) {
            for (int i = 0; i < fluids.getTanks(); i++) {
                var fluid = fluids.getFluidInTank(i);
                if (fluid.isEmpty()) continue;
                var bucket = new ItemStack(fluid.getFluid().getBucket());
                if (bucket.isEmpty()) bucket = new ItemStack(Items.BUCKET);
                bucket.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME, fluid.getHoverName().copy().append(" · " + fluid.getAmount() + " mB"));
                contents.add(bucket);
            }
        }
    }
}
