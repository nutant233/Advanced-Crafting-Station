package io.github.nutant;

import io.github.nutant.api.StationTypes;

import net.minecraft.core.NonNullList;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.CraftingContainer;
import net.minecraft.world.inventory.TransientCraftingContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;

import it.unimi.dsi.fastutil.objects.Object2ObjectOpenCustomHashMap;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.ObjectOpenHashSet;

import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

final class Engine {

    record Preview(ItemStack result, int containers, List<ItemStack> materials, List<ItemStack> missing) {}

    private record Key(ResourceLocation type, ResourceLocation id) {}

    private record Plan(Key key, List<ItemStack> grid, StationTypes.Match recipe, ItemStack result, FluidStack[] fluids) {}

    private static final AbstractContainerMenu MENU = new AbstractContainerMenu(null, -1) {

        @Override
        public ItemStack quickMoveStack(Player player, int slot) {
            return ItemStack.EMPTY;
        }

        @Override
        public boolean stillValid(Player player) {
            return false;
        }
    };

    private final Level level;
    private final Stock stock;
    private final List<Plan> library = new ObjectArrayList<>();
    private final Object2ObjectOpenCustomHashMap<ItemStack, Plan> producers = new Object2ObjectOpenCustomHashMap<>(Stock.SAME);
    private final Set<Key> path = new ObjectOpenHashSet<>();
    private int budget = 8192;

    private Engine(StationEntity station, Player player, StorageView view) {
        level = station.getLevel();
        stock = new Stock(station, player, view);
    }

    private static CraftingContainer grid(List<ItemStack> template) {
        var items = NonNullList.withSize(9, ItemStack.EMPTY);
        for (int i = 0; i < 9; i++) items.set(i, template.get(i).copyWithCount(1));
        return new TransientCraftingContainer(MENU, 3, 3, items);
    }

    static ItemStack result(StationEntity station) {
        Plan plan = resolve(station, false);
        return plan == null ? ItemStack.EMPTY : plan.result;
    }

    static List<ResourceLocation> choices(StationEntity station) {
        Level level = station.getLevel();
        ResourceLocation type = station.type;
        if (level == null || type == null || !station.unlocked(type)) return List.of();
        CraftingContainer grid = grid(station.grid);
        List<ResourceLocation> result = new ObjectArrayList<>();
        if (grid.isEmpty()) return List.of();
        if (StationTypes.CRAFTING.equals(type)) {
            // Keep vanilla priority for the default selection, independent of the sorted alternatives.
            var manager = level.getRecipeManager();
            var crafting = net.minecraft.world.item.crafting.RecipeType.CRAFTING;
            var input = grid.asCraftInput();
            var first = manager.getRecipeFor(crafting, input, level);
            if (first.isEmpty()) return List.of();
            var primary = first.get().id();
            for (var recipe : manager.getRecipesFor(crafting, input, level)) {
                var output = recipe.value().assemble(input, level.registryAccess());
                if (!output.isEmpty() && output.isItemEnabled(level.enabledFeatures())) result.add(recipe.id());
            }
            result.sort(java.util.Comparator.naturalOrder());
            if (result.remove(primary)) result.add(0, primary);
            return result;
        }
        for (var match : StationTypes.find(type, level, grid, null)) {
            if (!match.matches(level, grid)) continue;
            var stack = match.assemble(level, grid);
            if (!stack.isEmpty() && stack.isItemEnabled(level.enabledFeatures())) result.add(match.id());
        }
        return result;
    }

    private static Plan resolve(StationEntity station, boolean fluid) {
        return resolve(station, station.type, station.recipeId, station.grid, fluid);
    }

    private static Plan resolve(StationEntity station, ResourceLocation type, ResourceLocation selected, List<ItemStack> template, boolean fluid) {
        Level level = station.getLevel();
        if (level == null || type == null || !station.unlocked(type) || template.size() != 9) return null;
        var grid = grid(template);
        for (var recipe : StationTypes.find(type, level, grid, selected)) {
            if (selected != null && !selected.equals(recipe.id())) continue;
            if (!recipe.matches(level, grid)) continue;
            ItemStack output = recipe.assemble(level, grid);
            if (output.isEmpty() || !output.isItemEnabled(level.enabledFeatures())) continue;
            return plan(level, template, grid, type, recipe, output, fluid);
        }
        return null;
    }

    private static Plan plan(Level level, List<ItemStack> template, CraftingContainer grid, ResourceLocation type, StationTypes.Match recipe, ItemStack output, boolean fluid) {
        FluidStack[] fluids = new FluidStack[9];
        if (fluid && !recipe.isSpecial()) {
            var remaining = recipe.remaining(level, grid);
            for (int i = 0; i < Math.min(9, remaining.size()); i++) {
                ItemStack input = grid.getItem(i);
                ItemStack rest = remaining.get(i);
                if (input.isEmpty() || rest.isEmpty()) continue;
                // A virtual container must empty into exactly the recipe's returned container.
                var handler = input.copy().getCapability(Capabilities.FluidHandler.ITEM);
                if (handler == null) continue;
                FluidStack drained = handler.drain(Integer.MAX_VALUE, IFluidHandler.FluidAction.EXECUTE);
                if (!drained.isEmpty() && ItemStack.matches(rest, handler.getContainer())) fluids[i] = drained;
            }
        }
        return new Plan(new Key(type, recipe.id()), template, recipe, output.copy(), fluids);
    }

    static Preview preview(StationEntity station, Player player) {
        return preview(station, player, null);
    }

    static Preview preview(StationEntity station, Player player, StorageView view) {
        Engine engine = new Engine(station, player, view);
        Plan plan = resolve(station, station.fluid);
        List<ItemStack> materials = engine.stock.materials(), missing = new ObjectArrayList<>();
        int times = Math.max(1, Math.min(4096, station.amount));
        if (plan != null) {
            var grid = grid(plan.grid);
            for (int i = 0; i < 9; i++) {
                ItemStack desired = plan.grid.get(i);
                if (desired.isEmpty()) continue;
                int need = times;
                if (plan.fluids[i] != null) {
                    while (need > 0 && engine.stock.drain(plan.fluids[i])) need--;
                }
                need -= engine.stock.takeExact(desired, need);
                if (need == 0) continue;
                var accepts = engine.alternatives(plan, grid, i);
                while (need > 0) {
                    ItemStack taken = engine.stock.take(accepts, need);
                    if (taken.isEmpty()) break;
                    need -= taken.getCount();
                }
                if (need > 0) add(missing, desired, need);
            }
        }
        return new Preview(plan == null ? ItemStack.EMPTY : plan.result, engine.stock.containers, materials, missing);
    }

    private static void add(List<ItemStack> list, ItemStack type, int count) {
        for (ItemStack stack : list) {
            if (ItemStack.isSameItemSameComponents(type, stack)) {
                stack.grow(count);
                return;
            }
        }
        list.add(type.copyWithCount(count));
    }

    static int craft(StationEntity station, Player player, int times, boolean chain) {
        if (station.getLevel() == null || station.getLevel().isClientSide || player.isSpectator()) return 0;
        Plan target = resolve(station, station.fluid);
        if (target == null) return 0;
        Engine engine = new Engine(station, player, null);
        if (chain) {
            if (station.source != 2) engine.load(station, station.favorites);
            if (station.source != 1) engine.load(station, station.history);
        }
        int limit = times < 0 ? 4096 : Math.min(times, 4096);
        int done = 0;
        int batch = limit;
        while (done < limit) {
            batch = Math.min(batch, limit - done);
            if (batch > 1 && !engine.bulk(target, batch)) {
                batch /= 2;
                continue;
            }
            if (batch == 1 && !engine.make(target)) break;
            done += batch;
            engine.stock.checkpoint();
        }
        return done > 0 && engine.stock.commit() ? done : 0;
    }

    private void load(StationEntity station, List<Pattern> patterns) {
        for (Pattern pattern : patterns) {
            Plan plan = resolve(station, pattern.type(), pattern.recipeId(), pattern.grid(), station.fluid);
            if (plan != null && ItemStack.isSameItemSameComponents(plan.result, pattern.result())) {
                library.add(plan);
                producers.putIfAbsent(plan.result, plan);
            }
        }
    }

    // Only vanilla fixed-output recipes with exact inputs and no remainders are linear.
    // Any unsupported edge undoes the entire branch before retrying smaller batches.
    private boolean bulk(Plan plan, int times) {
        if (!StationTypes.linear(plan.recipe)) return false;
        if (--budget < 0 || path.size() >= 16 || !path.add(plan.key)) return false;
        int mark = stock.mark();
        boolean success = false;
        try {
            var grid = grid(plan.grid);
            if (!plan.recipe.matches(level, grid) || !ItemStack.matches(plan.result, plan.recipe.assemble(level, grid)))
                return false;
            for (ItemStack remaining : plan.recipe.remaining(level, grid)) if (!remaining.isEmpty()) return false;
            for (int i = 0; i < 9; i++) {
                ItemStack desired = plan.grid.get(i);
                if (desired.isEmpty()) continue;
                if (plan.fluids[i] != null) return false;
                int need = times - stock.takeExact(desired, times);
                if (need == 0) continue;
                Plan producer = producers.get(desired);
                if (producer == null) return false;
                int crafts = 1 + (need - 1) / producer.result.getCount();
                if (!bulk(producer, crafts) || stock.takeExact(desired, need) != need) return false;
            }
            success = stock.produce(plan.result, times);
            return success;
        } finally {
            path.remove(plan.key);
            if (!success) stock.rollback(mark);
        }
    }

    private boolean make(Plan plan) {
        if (--budget < 0 || path.size() >= 16 || !path.add(plan.key)) return false;
        int mark = stock.mark();
        boolean success = false;
        try {
            var grid = grid(plan.grid);
            int virtual = 0;
            for (int i = 0; i < 9; i++) {
                ItemStack desired = plan.grid.get(i);
                if (desired.isEmpty()) continue;
                if (plan.fluids[i] != null && stock.drain(plan.fluids[i])) {
                    virtual |= 1 << i;
                    continue;
                }
                if (stock.takeExact(desired, 1) == 1) continue;
                var accepts = alternatives(plan, grid, i);
                ItemStack actual = stock.take(accepts, 1);
                if (actual.isEmpty()) actual = intermediate(accepts);
                if (actual.isEmpty()) return false;
                grid.setItem(i, actual);
            }
            if (!plan.recipe.matches(level, grid)) return false;
            ItemStack result = plan.recipe.assemble(level, grid);
            if (!ItemStack.matches(result, plan.result)) return false;
            var rest = plan.recipe.remaining(level, grid);
            for (int i = 0; i < Math.min(9, rest.size()); i++) {
                if ((virtual & (1 << i)) == 0 && !stock.produce(rest.get(i), 1)) return false;
            }
            success = stock.produce(result, 1);
            return success;
        } finally {
            path.remove(plan.key);
            if (!success) stock.rollback(mark);
        }
    }

    private ItemStack intermediate(Predicate<ItemStack> accepts) {
        for (Plan candidate : library) {
            if (budget <= 0) break;
            if (!accepts.test(candidate.result)) continue;
            if (make(candidate)) return stock.take(s -> ItemStack.isSameItemSameComponents(s, candidate.result), 1);
        }
        return ItemStack.EMPTY;
    }

    // Test the real recipe with a single replacement, covering mirrored and shapeless recipes alike.
    private Predicate<ItemStack> alternatives(Plan plan, CraftingContainer grid, int index) {
        return stack -> {
            ItemStack previous = grid.getItem(index);
            grid.setItem(index, stack.copyWithCount(1));
            try {
                return plan.recipe.matches(level, grid) && ItemStack.matches(plan.result, plan.recipe.assemble(level, grid));
            } finally {
                grid.setItem(index, previous);
            }
        };
    }
}
