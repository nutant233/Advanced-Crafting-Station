package io.github.nutant;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemHandlerHelper;
import net.neoforged.neoforge.items.wrapper.PlayerMainInvWrapper;

import it.unimi.dsi.fastutil.Hash;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.objects.Object2ObjectOpenCustomHashMap;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.ReferenceOpenHashSet;

import java.util.List;
import java.util.function.Predicate;

import static net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction.EXECUTE;
import static net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction.SIMULATE;

/**
 * One server request. Reservations, including intermediate products, are reversible until commit.
 */
final class Stock {

    // Keys are private count-one copies. Counts never affect the hash or component comparison.
    static final Hash.Strategy<ItemStack> SAME = new Hash.Strategy<>() {

        @Override
        public int hashCode(ItemStack stack) {
            return stack == null ? 0 : ItemStack.hashItemAndComponents(stack);
        }

        @Override
        public boolean equals(ItemStack a, ItemStack b) {
            return a == b || a != null && b != null && ItemStack.isSameItemSameComponents(a, b);
        }
    };

    private static final class Entry {

        final ItemStack key;
        int available, displayed, used, produced;

        Entry(ItemStack stack) {
            key = stack.copyWithCount(1);
        }
    }

    private record Slot(IItemHandler owner, int index, Entry entry, int capacity) {}

    private record Drain(IFluidHandler tank, FluidStack amount) {}

    private final Object2ObjectOpenCustomHashMap<ItemStack, Entry> index = new Object2ObjectOpenCustomHashMap<>(SAME);
    private final ObjectArrayList<Entry> entries = new ObjectArrayList<>();
    private final ObjectArrayList<Slot> slots = new ObjectArrayList<>();
    private final ObjectArrayList<IFluidHandler> tanks = new ObjectArrayList<>();
    private final ObjectArrayList<Drain> drains = new ObjectArrayList<>();
    // Signed item deltas and fluid reservations share a single nesting order.
    private final ObjectArrayList<Object> undo = new ObjectArrayList<>();
    private final IntArrayList deltas = new IntArrayList();
    private final StationEntity station;
    private final Player player;
    private final PlayerMainInvWrapper inventory;
    int containers;
    private int scanned;

    Stock(StationEntity station, Player player, StorageView view) {
        this.station = station;
        this.player = player;
        inventory = new PlayerMainInvWrapper(player.getInventory());
        add(station.buffer);
        BlockPos center = station.getBlockPos();
        int r = Math.min(16, station.range);
        var seen = new ReferenceOpenHashSet<net.neoforged.neoforge.transfer.ResourceHandler<net.neoforged.neoforge.transfer.item.ItemResource>>();
        var seenTanks = new ReferenceOpenHashSet<net.neoforged.neoforge.transfer.ResourceHandler<net.neoforged.neoforge.transfer.fluid.FluidResource>>();
        if (station.getLevel() instanceof ServerLevel level) {
            for (int x = (center.getX() - r) >> 4; x <= (center.getX() + r) >> 4; x++) {
                for (int z = (center.getZ() - r) >> 4; z <= (center.getZ() + r) >> 4; z++) {
                    var chunk = level.getChunkSource().getChunkNow(x, z);
                    if (chunk == null) continue;
                    for (BlockEntity be : chunk.getBlockEntities().values()) {
                        BlockPos pos = be.getBlockPos();
                        if (be == station || be.isRemoved() || Math.abs(pos.getX() - center.getX()) > r || Math.abs(pos.getY() - center.getY()) > r || Math.abs(pos.getZ() - center.getZ()) > r)
                            continue;
                        var items = level.getCapability(Capabilities.Item.BLOCK, pos, be.getBlockState(), be, null);
                        var tank = level.getCapability(Capabilities.Fluid.BLOCK, pos, be.getBlockState(), be, null);
                        boolean hasItems = items != null && seen.add(items);
                        boolean hasTank = tank != null && seenTanks.add(tank);
                        var itemView = hasItems ? IItemHandler.of(items) : null;
                        var fluidView = hasTank ? IFluidHandler.of(tank) : null;
                        if (hasItems) add(itemView);
                        if (hasTank) tanks.add(fluidView);
                        if (hasItems || hasTank) {
                            containers++;
                            if (view != null) view.add(be, itemView, fluidView);
                        }
                    }
                }
            }
        }
        add(inventory);
    }

    private void add(IItemHandler handler) {
        int count = handler.getSlots();
        for (int i = 0; i < count && (handler == inventory || scanned < 32768); i++, scanned++) {
            ItemStack stack = handler.getStackInSlot(i);
            if (stack.isEmpty()) continue;
            ItemStack available = handler.extractItem(i, Math.min(4096, stack.getCount()), true);
            if (available.isEmpty()) continue;
            Entry entry = entry(available);
            int capacity = Math.min(4096, available.getCount());
            entry.available += capacity;
            entry.displayed += Math.min(Integer.MAX_VALUE - entry.displayed, stack.getCount());
            slots.add(new Slot(handler, i, entry, capacity));
        }
    }

    private Entry entry(ItemStack type) {
        Entry entry = index.get(type);
        if (entry == null) {
            entry = new Entry(type);
            index.put(entry.key, entry);
            entries.add(entry);
        }
        return entry;
    }

    List<ItemStack> materials() {
        var totals = new ObjectArrayList<ItemStack>(entries.size());
        for (Entry entry : entries) if (entry.displayed > 0) totals.add(entry.key.copyWithCount(entry.displayed));
        return totals;
    }

    int mark() {
        return undo.size();
    }

    void rollback(int mark) {
        while (undo.size() > mark) {
            Object change = undo.pop();
            int delta = deltas.popInt();
            if (change instanceof Entry entry) {
                if (delta > 0) entry.produced -= delta;
                else entry.used += delta;
            } else if (delta == 0) drains.pop();
            else((FluidStack) change).shrink(delta);
        }
    }

    // A successful top-level craft can no longer be undone by a later failed attempt.
    void checkpoint() {
        undo.clear();
        deltas.clear();
    }

    private int reserve(Entry entry, int count) {
        int n = (int) Math.min(count, (long) entry.available + entry.produced - entry.used);
        if (n <= 0 || entry.used > Integer.MAX_VALUE - n) return 0;
        entry.used += n;
        undo.add(entry);
        deltas.add(-n);
        return n;
    }

    int takeExact(ItemStack type, int count) {
        Entry entry = index.get(type);
        return entry == null ? 0 : reserve(entry, count);
    }

    ItemStack take(Predicate<ItemStack> accepts, int count) {
        for (int i = 0; i < entries.size(); i++) {
            Entry entry = entries.get(i);
            if ((long) entry.available + entry.produced <= entry.used || !accepts.test(entry.key)) continue;
            int n = reserve(entry, count);
            if (n > 0) return entry.key.copyWithCount(n);
        }
        return ItemStack.EMPTY;
    }

    boolean produce(ItemStack stack, int times) {
        if (stack.isEmpty()) return true;
        Entry entry = entry(stack);
        long amount = (long) stack.getCount() * times;
        if (amount > Integer.MAX_VALUE - entry.produced) return false;
        entry.produced += (int) amount;
        undo.add(entry);
        deltas.add((int) amount);
        return true;
    }

    boolean drain(FluidStack fluid) {
        int mark = mark();
        int left = fluid.getAmount();
        for (IFluidHandler tank : tanks) {
            FluidStack existing = null;
            for (Drain d : drains) {
                if (d.tank == tank && FluidStack.isSameFluidSameComponents(d.amount, fluid)) {
                    existing = d.amount;
                    break;
                }
            }
            int reserved = existing == null ? 0 : existing.getAmount();
            int request = reserved + Math.min(Integer.MAX_VALUE - reserved, left);
            FluidStack found = tank.drain(fluid.copyWithAmount(request), SIMULATE);
            int n = Math.min(left, found.getAmount() - reserved);
            if (n <= 0 || !FluidStack.isSameFluidSameComponents(found, fluid)) continue;
            if (existing == null) {
                drains.add(new Drain(tank, fluid.copyWithAmount(n)));
                undo.add(drains.top());
                deltas.add(0);
            } else {
                existing.grow(n);
                undo.add(existing);
                deltas.add(n);
            }
            left -= n;
            if (left == 0) return true;
        }
        rollback(mark);
        return false;
    }

    // Never refund a simulated stack. If a handler's answer changed, restore only what actually left it.
    boolean commit() {
        List<Runnable> refunds = new ObjectArrayList<>();
        boolean success = false;
        try {
            for (Slot slot : slots) {
                int count = Math.min(slot.capacity, slot.entry.used);
                if (count == 0) continue;
                ItemStack actual = slot.owner.extractItem(slot.index, count, false);
                if (!actual.isEmpty()) refunds.add(() -> store(slot.owner.insertItem(slot.index, actual, false)));
                if (actual.getCount() != count || !ItemStack.isSameItemSameComponents(actual, slot.entry.key)) return false;
                slot.entry.used -= count;
            }
            for (Entry entry : entries) if (entry.used > entry.produced) return false;
            for (Drain d : drains) {
                FluidStack actual = d.tank.drain(d.amount.copy(), EXECUTE);
                if (!actual.isEmpty()) refunds.add(() -> d.tank.fill(actual, EXECUTE));
                if (!FluidStack.matches(actual, d.amount)) return false;
            }
            success = true;
        } finally {
            if (!success) for (int i = refunds.size() - 1; i >= 0; i--) refunds.get(i).run();
        }
        for (Entry entry : entries) {
            int remaining = entry.produced - entry.used;
            if (remaining > 0) store(entry.key.copyWithCount(remaining));
        }
        return true;
    }

    private void store(ItemStack stack) {
        while (!stack.isEmpty()) {
            ItemStack part = stack.split(Math.max(1, stack.getMaxStackSize()));
            part = ItemHandlerHelper.insertItemStacked(station.buffer, part, false);
            part = ItemHandlerHelper.insertItemStacked(inventory, part, false);
            if (!part.isEmpty()) player.drop(part, false);
        }
    }
}
