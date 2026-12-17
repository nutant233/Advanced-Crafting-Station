package io.github.nutant.api;

import net.minecraft.core.NonNullList;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.CraftingContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.item.crafting.ShapelessRecipe;
import net.minecraft.world.item.crafting.StonecutterRecipe;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Predicate;

/** Station modes. Register on both sides during common setup, not during datapack reload. */
public final class StationTypes {

    public static final ResourceLocation CRAFTING = ResourceLocation.fromNamespaceAndPath("minecraft", "crafting");
    public static final ResourceLocation STONECUTTING = ResourceLocation.fromNamespaceAndPath("minecraft", "stonecutting");
    public static final ResourceLocation SMITHING = ResourceLocation.fromNamespaceAndPath("minecraft", "smithing");

    /** Read recipes from the supplied level on each call. Match IDs must be stable and unique within a mode. */
    @FunctionalInterface
    public interface Finder {

        List<? extends Match> find(Level level, CraftingContainer grid);
    }

    /**
     * One possible recipe for a 3x3, row-major, one-item-per-occupied-slot pattern.
     * All operations must be side-effect free. The grid is borrowed and must not be retained.
     * matches and assemble are called again for actual ingredients, including substitutions.
     */
    public interface Match {

        ResourceLocation id();

        boolean matches(Level level, CraftingContainer grid);

        ItemStack assemble(Level level, CraftingContainer grid);

        /** Return a stack for each slot to give back after crafting, e.g. an empty bucket. */
        default List<ItemStack> remaining(Level level, CraftingContainer grid) {
            return NonNullList.withSize(9, ItemStack.EMPTY);
        }

        /** Special recipes do not allow virtual fluid containers. */
        default boolean isSpecial() {
            return false;
        }
    }

    private record Mode(Component name, Predicate<ItemStack> unlock, Finder finder) {}

    private static volatile Map<ResourceLocation, Mode> modes = Map.of();
    private static volatile List<ResourceLocation> orderedIds = List.of();

    static {
        register(CRAFTING, Blocks.CRAFTING_TABLE.getName(), stack -> true, (level, grid) -> {
            var recipe = level.getRecipeManager().getRecipeFor(RecipeType.CRAFTING, grid, level);
            return recipe.isPresent() ? List.of(new Vanilla(recipe.get(), 9)) : List.of();
        });
        register(STONECUTTING, Blocks.STONECUTTER.getName(), stack -> stack.is(Items.STONECUTTER),
                (level, grid) -> findVanilla(level, grid, RecipeType.STONECUTTING, 1));
        register(SMITHING, Blocks.SMITHING_TABLE.getName(), stack -> stack.is(Items.SMITHING_TABLE),
                (level, grid) -> findVanilla(level, grid, RecipeType.SMITHING, 3));
    }

    private StationTypes() {}

    /** Register a mode unlocked by the supplied upgrade predicate. The upgrade stack is read-only. */
    public static synchronized void register(ResourceLocation id, Component name, Predicate<ItemStack> unlock, Finder finder) {
        Objects.requireNonNull(id);
        if (modes.containsKey(id)) throw new IllegalArgumentException("Duplicate station mode: " + id);
        var copy = new LinkedHashMap<>(modes);
        copy.put(id, new Mode(name.copy(), Objects.requireNonNull(unlock), Objects.requireNonNull(finder)));
        var sorted = new ArrayList<>(copy.keySet());
        sorted.sort(java.util.Comparator.comparing(ResourceLocation::getNamespace).thenComparing(ResourceLocation::getPath));
        modes = copy;
        orderedIds = List.copyOf(sorted);
    }

    /** Immutable, stable across registration order when the same mods are installed. */
    public static List<ResourceLocation> ids() {
        return orderedIds;
    }

    /** Check one mode without allocating a list of every unlocked mode. */
    public static boolean unlocked(ResourceLocation type, ItemStack upgrade) {
        Mode mode = modes.get(type);
        return mode != null && mode.unlock.test(upgrade);
    }

    public static List<ResourceLocation> unlocked(ItemStack upgrade) {
        var result = new ArrayList<ResourceLocation>();
        modes.forEach((id, mode) -> {
            if (mode.unlock.test(upgrade)) result.add(id);
        });
        return List.copyOf(result);
    }

    public static Component name(ResourceLocation type) {
        Mode mode = modes.get(type);
        return mode == null ? Component.literal(String.valueOf(type)) : mode.name.copy();
    }

    /** Resolve against the current recipe manager so reloads cannot leave cached recipes behind. */
    public static List<? extends Match> find(ResourceLocation type, Level level, CraftingContainer grid, ResourceLocation selected) {
        Mode mode = modes.get(type);
        if (mode == null) return List.of();
        if (selected != null && (CRAFTING.equals(type) || STONECUTTING.equals(type) || SMITHING.equals(type))) {
            Recipe<?> recipe = level.getRecipeManager().byKey(selected).orElse(null);
            if (CRAFTING.equals(type) && recipe instanceof net.minecraft.world.item.crafting.CraftingRecipe crafting && recipe.getType() == RecipeType.CRAFTING)
                return List.of(new Vanilla(crafting, 9));
            if (STONECUTTING.equals(type) && recipe instanceof StonecutterRecipe stone && recipe.getType() == RecipeType.STONECUTTING)
                return List.of(new Vanilla(stone, 1));
            if (SMITHING.equals(type) && recipe instanceof net.minecraft.world.item.crafting.SmithingRecipe smith && recipe.getType() == RecipeType.SMITHING)
                return List.of(new Vanilla(smith, 3));
            return List.of();
        }
        return mode.finder.find(level, grid);
    }

    private static <R extends Recipe<net.minecraft.world.Container>> List<Match> findVanilla(Level level, CraftingContainer grid, RecipeType<R> type, int size) {
        if (!fits(grid, size)) return List.of();
        List<Match> matches = new ArrayList<>();
        for (R recipe : level.getRecipeManager().getRecipesFor(type, grid, level)) matches.add(new Vanilla(recipe, size));
        return matches;
    }

    private static boolean fits(CraftingContainer grid, int size) {
        for (int i = size; i < 9; i++) if (!grid.getItem(i).isEmpty()) return false;
        return !grid.isEmpty();
    }

    /** Linear batches are restricted to known vanilla implementations, never third-party recipes. */
    public static boolean linear(Match match) {
        if (!(match instanceof Vanilla vanilla)) return false;
        Class<?> type = vanilla.recipe.getClass();
        return type == ShapedRecipe.class || type == ShapelessRecipe.class || type == StonecutterRecipe.class;
    }

    private record Vanilla(Recipe<? super CraftingContainer> recipe, int slots) implements Match {

        @Override
        public ResourceLocation id() {
            return recipe.getId();
        }

        @Override
        public boolean matches(Level level, CraftingContainer grid) {
            return fits(grid, slots) && recipe.matches(grid, level);
        }

        @Override
        public ItemStack assemble(Level level, CraftingContainer grid) {
            return recipe.assemble(grid, level.registryAccess());
        }

        @Override
        public List<ItemStack> remaining(Level level, CraftingContainer grid) {
            return recipe.getRemainingItems(grid);
        }

        @Override
        public boolean isSpecial() {
            return recipe.isSpecial();
        }
    }
}
