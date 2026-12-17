package io.github.nutant;

import io.github.nutant.api.StationTypes;

import net.minecraft.core.NonNullList;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.CraftingContainer;
import net.minecraft.world.inventory.TransientCraftingContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.transfer.access.ItemAccess;
import net.neoforged.neoforge.transfer.fluid.FluidUtil;
import net.neoforged.neoforge.transfer.transaction.Transaction;

import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.ObjectOpenHashSet;
import it.unimi.dsi.fastutil.objects.Reference2ObjectOpenHashMap;

import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

final class Engine {

    record Preview(ItemStack result, int containers, List<ItemStack> materials, List<ItemStack> missing) {}

    private record Key(Identifier type, Identifier id) {}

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
    private final StationEntity station;
    // These are references to the station's indexes. Resolutions, including misses, last one request.
    private PatternLibrary[] libraries;
    private Reference2ObjectOpenHashMap<Pattern, Plan> resolved;
    private final Set<Key> path = new ObjectOpenHashSet<>();
    private int budget = 8192;

    private Engine(StationEntity station, Player player, StorageView view) {
        this.station = station;
        level = station.getLevel();
        stock = new Stock(station, player, view);
    }

    static CraftingContainer grid(List<ItemStack> template) {
        var items = new TransientCraftingContainer(MENU, 3, 3);
        for (int i = 0; i < 9; i++) items.setItem(i, template.get(i).copyWithCount(1));
        return items;
    }

    static ItemStack result(StationEntity station) {
        Plan plan = resolve(station, false);
        return plan == null ? ItemStack.EMPTY : plan.result;
    }

    static List<Identifier> choices(StationEntity station) {
        Level level = station.getLevel();
        Identifier type = station.type;
        if (!(level instanceof net.minecraft.server.level.ServerLevel) || type == null || !station.unlocked(type)) return List.of();
        CraftingContainer grid = grid(station.grid);
        List<Identifier> result = new ObjectArrayList<>();
        if (grid.isEmpty()) return List.of();
        if (StationTypes.CRAFTING.equals(type)) {
            // Keep vanilla priority for the default selection, independent of the sorted alternatives.
            var manager = ((net.minecraft.server.level.ServerLevel) level).recipeAccess();
            var crafting = net.minecraft.world.item.crafting.RecipeType.CRAFTING;
            var input = grid.asCraftInput();
            var first = manager.getRecipeFor(crafting, input, level);
            if (first.isEmpty()) return List.of();
            var primary = first.get().id().identifier();
            for (var recipe : manager.recipeMap().getRecipesFor(crafting, input, level).toList()) {
                var output = recipe.value().assemble(input);
                if (!output.isEmpty() && output.isItemEnabled(level.enabledFeatures())) result.add(recipe.id().identifier());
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

    private static Plan resolve(StationEntity station, Identifier type, Identifier selected, List<ItemStack> template, boolean fluid) {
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

    private static Plan plan(Level level, List<ItemStack> template, CraftingContainer grid, Identifier type, StationTypes.Match recipe, ItemStack output, boolean fluid) {
        FluidStack[] fluids = new FluidStack[9];
        if (fluid && !recipe.isSpecial()) {
            var remaining = recipe.remaining(level, grid);
            for (int i = 0; i < Math.min(9, remaining.size()); i++) {
                ItemStack input = grid.getItem(i);
                ItemStack rest = remaining.get(i);
                if (input.isEmpty() || rest.isEmpty()) continue;
                // A virtual container must empty into exactly the recipe's returned container.
                // A bucket changes item type on draining. A direct stack access cannot replace it.
                var slot = new net.neoforged.neoforge.transfer.item.ItemStacksResourceHandler(NonNullList.withSize(1, input.copy()));
                var access = ItemAccess.forHandlerIndexStrict(slot, 0);
                var handler = access.getCapability(Capabilities.Fluid.ITEM);
                if (handler == null || handler.size() == 0) continue;
                try (var tx = Transaction.openRoot()) {
                    var drained = FluidUtil.getStack(handler, 0);
                    if (!drained.isEmpty() && handler.extract(0, handler.getResource(0), drained.getAmount(), tx) == drained.getAmount() && ItemStack.matches(rest, access.getResource().toStack(access.getAmount()))) fluids[i] = drained;
                }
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
        if (station.getLevel() == null || station.getLevel().isClientSide() || player.isSpectator()) return 0;
        Plan target = resolve(station, station.fluid);
        if (target == null) return 0;
        Engine engine = new Engine(station, player, null);
        if (chain) {
            engine.libraries = switch (station.source) {
                case 1 -> new PatternLibrary[] { station.favorites };
                case 2 -> new PatternLibrary[] { station.history };
                default -> new PatternLibrary[] { station.favorites, station.history };
            };
            engine.resolved = new Reference2ObjectOpenHashMap<>();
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

    private Plan producer(Pattern pattern) {
        Plan plan = resolved.get(pattern);
        if (plan != null || resolved.containsKey(pattern)) return plan;
        plan = resolve(station, pattern.type(), pattern.recipeId(), pattern.grid(), station.fluid);
        if (plan != null && !Stock.SAME.equals(plan.result, pattern.result())) plan = null;
        resolved.put(pattern, plan);
        return plan;
    }

    private boolean produceExact(ItemStack desired, int need, boolean batch) {
        if (libraries == null) return false;
        for (var library : libraries) {
            var bucket = library.producers(desired);
            if (bucket == null) continue;
            for (int i = 0; i < bucket.size() && budget > 0; i++) {
                Plan plan = producer(bucket.get(i));
                if (plan == null || path.contains(plan.key)) continue;
                int mark = stock.mark();
                int crafts = 1 + (need - 1) / plan.result.getCount();
                boolean made = batch ? bulk(plan, crafts) : make(plan);
                if (made && stock.takeExact(desired, need) == need) return true;
                stock.rollback(mark);
            }
        }
        return false;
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
                if (!produceExact(desired, need, true)) return false;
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
                if (actual.isEmpty() && produceExact(desired, 1, false)) continue;
                if (actual.isEmpty()) actual = substitute(desired, accepts);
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

    // A tag, mirrored pattern or custom rule can accept other outputs. Test the saved
    // output against the caller first, without resolving the producer's recipe.
    private ItemStack substitute(ItemStack desired, Predicate<ItemStack> accepts) {
        if (libraries == null) return ItemStack.EMPTY;
        for (var library : libraries) {
            for (int i = 0; i < library.size() && budget > 0; i++) {
                Pattern pattern = library.get(i);
                ItemStack output = pattern.result();
                if (Stock.SAME.equals(desired, output) || !accepts.test(output)) continue;
                Plan candidate = producer(pattern);
                if (candidate == null || path.contains(candidate.key)) continue;
                int mark = stock.mark();
                if (make(candidate) && stock.takeExact(output, 1) == 1) return output.copyWithCount(1);
                stock.rollback(mark);
            }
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
