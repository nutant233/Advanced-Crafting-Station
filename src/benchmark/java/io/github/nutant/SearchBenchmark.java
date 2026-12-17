package io.github.nutant;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.inventory.TransientCraftingContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.RecipeType;
import net.neoforged.fml.ModList;

import java.util.Arrays;
import java.util.Locale;
import java.util.function.IntSupplier;

@net.neoforged.fml.common.EventBusSubscriber(modid = StationMod.ID)
public class SearchBenchmark {

    private static final StationGameTests TESTS = new StationGameTests("searchbenchmark", 1200,
            new StationGameTests.Case("lookup", SearchBenchmark::lookup));

    @net.neoforged.bus.api.SubscribeEvent
    public static void registerFunctions(net.neoforged.neoforge.registries.RegisterEvent event) {
        TESTS.registerFunctions(event);
    }

    @net.neoforged.bus.api.SubscribeEvent
    public static void registerTests(net.neoforged.neoforge.event.RegisterGameTestsEvent event) {
        TESTS.registerTests(event);
    }

    private static volatile int sink;

    public static void lookup(GameTestHelper h) {
        var level = h.getLevel();
        var manager = level.recipeAccess();
        var crafting = RecipeType.CRAFTING;
        boolean frs = ModList.get().isLoaded("fastrecipesearch");
        String impl = manager.getClass().getName();
        // On 26.1 FRS mixes into RecipeMap rather than replacing RecipeManager.
        boolean mixed = Arrays.stream(manager.recipeMap().getClass().getInterfaces())
                .anyMatch(type -> type.getName().equals("io.github.nutant.fastrecipesearch.IRecipeMap"));
        h.assertTrue(frs == Boolean.getBoolean("station.expectedFrs") && frs == mixed, "Unexpected recipe manager: " + impl);
        var pos = new BlockPos(1, 1, 1);
        h.setBlock(pos, StationMod.BLOCK.get());
        var station = h.getBlockEntity(pos, StationEntity.class);
        var player = h.makeMockPlayer(net.minecraft.world.level.GameType.SURVIVAL);
        player.setPos(station.getBlockPos().getCenter());
        station.grid.set(0, new ItemStack(Items.DIRT));
        station.grid.set(1, new ItemStack(Items.FEATHER));
        var menu = station.createMenu(7, player.getInventory(), player);
        var grid = new TransientCraftingContainer(menu, 3, 3);
        grid.setItem(0, station.grid.get(0).copy());
        grid.setItem(1, station.grid.get(1).copy());
        var miss = new TransientCraftingContainer(menu, 3, 3);
        miss.setItem(0, new ItemStack(Items.BEDROCK));
        miss.setItem(8, new ItemStack(Items.FEATHER));
        var all = manager.recipeMap().byType(crafting);
        var extra = all.stream().filter(r -> r.id().identifier().getNamespace().equals(StationMod.ID) && r.id().identifier().getPath().startsWith("bench_")).count();
        System.out.printf("ACS_BENCH frs=%s manager=%s crafting=%d generated=%d%n", frs, impl, all.size(), extra);
        h.assertTrue(Engine.choices(station).size() == 2 && manager.getRecipeFor(crafting, miss.asCraftInput(), level).isEmpty(), "benchmark fixtures changed");
        measure("first_hit", () -> manager.getRecipeFor(crafting, grid.asCraftInput(), level).isPresent() ? 1 : 0, 1);
        measure("miss", () -> manager.getRecipeFor(crafting, miss.asCraftInput(), level).isPresent() ? 1 : 0, 0);
        measure("all_matches", () -> (int) manager.recipeMap().getRecipesFor(crafting, grid.asCraftInput(), level).count(), 2);
        measure("station_choices", () -> Engine.choices(station).size(), 2);
        measure("menu_cached", () -> {
            menu.refresh();
            return menu.value(StationMenu.OUTPUT_COUNT);
        }, 2);
        measure("menu_changed", () -> {
            var tmp = station.grid.get(0);
            station.grid.set(0, station.grid.get(1));
            station.grid.set(1, tmp);
            menu.refresh();
            return menu.value(StationMenu.OUTPUT_COUNT);
        }, 2);
        h.succeed();
    }

    private static void measure(String label, IntSupplier action, int expected) {
        for (int i = 0; i < 100; i++) sink = action.getAsInt();
        double[] batches = new double[21];
        for (int b = 0; b < batches.length; b++) {
            int total = 0;
            long start = System.nanoTime();
            for (int i = 0; i < 25; i++) total += action.getAsInt();
            batches[b] = (System.nanoTime() - start) / 25000.0;
            sink = total;
            if (total != expected * 25) throw new AssertionError(label + " returned " + total);
        }
        Arrays.sort(batches);
        System.out.printf(Locale.ROOT, "ACS_BENCH %s median_us=%.3f p95_batch_us=%.3f%n", label, batches[10], batches[19]);
    }
}
