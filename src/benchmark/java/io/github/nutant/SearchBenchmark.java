package io.github.nutant;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.inventory.CraftingContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.Arrays;
import java.util.Locale;
import java.util.function.IntSupplier;

@GameTestHolder(StationMod.ID)
@PrefixGameTestTemplate(false)
public class SearchBenchmark {

    private static volatile int sink;

    @GameTest(template = "empty", timeoutTicks = 1200)
    public static void lookup(GameTestHelper h) {
        var level = h.getLevel();
        var manager = level.getRecipeManager();
        var crafting = RecipeType.CRAFTING;
        boolean frs = ModList.get().isLoaded("fastrecipesearch");
        String impl = manager.getClass().getName();
        check(h, frs == Boolean.getBoolean("station.expectedFrs") && frs == impl.contains("fastrecipesearch"), "Unexpected recipe manager: " + impl);
        var pos = new BlockPos(1, 1, 1);
        h.setBlock(pos, StationMod.BLOCK.get());
        var station = (StationEntity) h.getBlockEntity(pos);
        var player = h.makeMockPlayer();
        player.setPos(net.minecraft.world.phys.Vec3.atCenterOf(station.getBlockPos()));
        station.grid.set(0, new ItemStack(Items.DIRT));
        station.grid.set(1, new ItemStack(Items.FEATHER));
        var menu = station.createMenu(7, player.getInventory(), player);
        var grid = Legacy.grid(menu, 3, 3, station.grid);
        var miss = new CraftingContainer(menu, 3, 3);
        miss.setItem(0, new ItemStack(Items.BEDROCK));
        miss.setItem(8, new ItemStack(Items.FEATHER));
        var all = manager.getAllRecipesFor(crafting);
        var extra = all.stream().filter(r -> r.getId().getNamespace().equals(StationMod.ID) && r.getId().getPath().startsWith("bench_")).count();
        System.out.printf("ACS_BENCH frs=%s manager=%s crafting=%d generated=%d%n", frs, impl, all.size(), extra);
        check(h, Engine.choices(station).size() == 2 && manager.getRecipeFor(crafting, miss, level).isEmpty(), "benchmark fixtures changed");
        measure("first_hit", () -> manager.getRecipeFor(crafting, grid, level).isPresent() ? 1 : 0, 1);
        measure("miss", () -> manager.getRecipeFor(crafting, miss, level).isPresent() ? 1 : 0, 0);
        measure("all_matches", () -> manager.getRecipesFor(crafting, grid, level).size(), 2);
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

    private static void check(GameTestHelper h, boolean valid, String message) {
        if (!valid) h.fail(message);
    }
}
