package io.github.nutant;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;

@net.neoforged.fml.common.EventBusSubscriber(modid = StationMod.ID)
public class StationTests {

    private static final StationGameTests TESTS = new StationGameTests("stationtests", 100,
            new StationGameTests.Case("browse_storage", StationTests::browseStorage),
            new StationGameTests.Case("batch", StationTests::batch),
            new StationGameTests.Case("fluid", StationTests::fluid),
            new StationGameTests.Case("menu", StationTests::menu),
            new StationGameTests.Case("large_chain", StationTests::largeChain),
            new StationGameTests.Case("cyclic_chain", StationTests::cyclicChain),
            new StationGameTests.Case("exact_nbt", StationTests::exactNbt),
            new StationGameTests.Case("chain", StationTests::chain));

    @net.neoforged.bus.api.SubscribeEvent
    public static void registerFunctions(net.neoforged.neoforge.registries.RegisterEvent event) {
        TESTS.registerFunctions(event);
    }

    @net.neoforged.bus.api.SubscribeEvent
    public static void registerTests(net.neoforged.neoforge.event.RegisterGameTestsEvent event) {
        TESTS.registerTests(event);
    }

    private static final BlockPos POS = new BlockPos(1, 1, 1);

    private static StationEntity place(GameTestHelper helper, int logs) {
        helper.setBlock(POS, StationMod.BLOCK.get());
        helper.setBlock(POS.east(), Blocks.CHEST);
        var chest = helper.getBlockEntity(POS.east(), ChestBlockEntity.class);
        chest.setItem(0, new ItemStack(Items.OAK_LOG, logs));
        var station = helper.getBlockEntity(POS, StationEntity.class);
        station.grid.set(0, new ItemStack(Items.OAK_LOG));
        return station;
    }

    public static void browseStorage(GameTestHelper helper) {
        var station = place(helper, 3);
        helper.setBlock(POS.west(), Blocks.CHEST);
        var west = helper.getBlockEntity(POS.west(), ChestBlockEntity.class);
        west.setItem(0, new ItemStack(Items.OAK_LOG, 7));
        var player = helper.makeMockPlayer(net.minecraft.world.level.GameType.SURVIVAL);
        player.setPos(station.getBlockPos().getCenter());
        var menu = station.createMenu(1, player.getInventory(), player);
        menu.clickMenuButton(player, StationMenu.MATERIALS);
        helper.assertTrue(menu.count(StationMenu.VIEW) == 10, "combined stock");
        menu.clickMenuButton(player, StationMenu.BROWSE);
        helper.assertTrue(menu.icon(StationMenu.VIEW + 1).is(Items.CHEST), "both chests listed");
        menu.clicked(StationMenu.SIZE * 2 + StationMenu.VIEW, 0, net.minecraft.world.inventory.ContainerInput.PICKUP, player);
        helper.assertTrue(menu.count(StationMenu.VIEW) == 7 && menu.getCarried().isEmpty(), "inspect only west chest");
        west.clearContent();
        menu.refresh();
        helper.assertTrue(menu.icon(StationMenu.VIEW).isEmpty(), "refresh empty chest");
        helper.setBlock(POS.west(), Blocks.AIR);
        menu.refresh();
        helper.assertTrue(menu.value(StationMenu.MODE) == StationMenu.DIRECTORY, "removed chest closes detail");
        menu.clickMenuButton(player, StationMenu.BROWSE);
        helper.assertTrue(menu.count(StationMenu.VIEW) == 3, "return to aggregate");
        helper.succeed();
    }

    private static int count(StationEntity station, Item item) {
        int n = 0;
        for (int i = 0; i < station.buffer.getSlots(); i++) {
            ItemStack stack = station.buffer.getStackInSlot(i);
            if (stack.is(item)) n += stack.getCount();
        }
        return n;
    }

    public static void batch(GameTestHelper helper) {
        var station = place(helper, 3);
        var player = helper.makeMockPlayer(net.minecraft.world.level.GameType.SURVIVAL);
        station.craft(player, 2, false);
        helper.assertTrue(count(station, Items.OAK_PLANKS) == 8, "batch yield");
        station.craft(player, -1, false);
        helper.assertTrue(count(station, Items.OAK_PLANKS) == 12, "exhausted stock");
        helper.assertTrue((helper.getBlockEntity(POS.east(), ChestBlockEntity.class)).isEmpty(), "logs consumed");
        var restored = new StationEntity(station.getBlockPos(), station.getBlockState());
        StationGameTests.restore(helper, restored, station.saveWithoutMetadata(helper.getLevel().registryAccess()));
        helper.assertTrue(count(restored, Items.OAK_PLANKS) == 12 && restored.history.size() == 1 && restored.grid.get(0).is(Items.OAK_LOG), "save and restore");
        helper.succeed();
    }

    static class TestBarrel extends net.minecraft.world.level.block.entity.BarrelBlockEntity {

        final net.neoforged.neoforge.transfer.fluid.FluidStacksResourceHandler fluid = new net.neoforged.neoforge.transfer.fluid.FluidStacksResourceHandler(1, 1000);

        TestBarrel(BlockPos pos) {
            super(pos, Blocks.BARREL.defaultBlockState());
        }
    }

    @net.neoforged.fml.common.EventBusSubscriber(modid = StationMod.ID)
    public static class TestCapabilities {

        @net.neoforged.bus.api.SubscribeEvent
        public static void register(net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent event) {
            event.registerBlockEntity(net.neoforged.neoforge.capabilities.Capabilities.Fluid.BLOCK,
                    net.minecraft.world.level.block.entity.BlockEntityType.BARREL, (be, side) -> be instanceof TestBarrel test ? test.fluid : null);
        }
    }

    public static void fluid(GameTestHelper helper) {
        var station = place(helper, 2);
        var player = helper.makeMockPlayer(net.minecraft.world.level.GameType.SURVIVAL);
        var tank = new TestBarrel(helper.absolutePos(POS.west()));
        tank.fluid.set(0, net.neoforged.neoforge.transfer.fluid.FluidResource.of(net.minecraft.world.level.material.Fluids.WATER), 1000);
        helper.setBlock(POS.west(), Blocks.BARREL);
        helper.getLevel().setBlockEntity(tank);
        // A cropped 1x2 input at the bottom right must return the bucket at station slot 8.
        station.grid.set(5, station.grid.set(0, ItemStack.EMPTY));
        station.grid.set(8, new ItemStack(Items.WATER_BUCKET));
        station.fluid = true;
        station.craft(player, 2, false);
        helper.assertTrue(tank.fluid.getAmountAsLong(0) == 0 && count(station, Items.CLAY_BALL) == 1 && count(station, Items.BUCKET) == 0, "virtual bucket");
        station.buffer.setStackInSlot(5, new ItemStack(Items.WATER_BUCKET));
        station.fluid = false;
        station.craft(player, 1, false);
        helper.assertTrue(count(station, Items.CLAY_BALL) == 2 && count(station, Items.BUCKET) == 1, "physical bucket");
        helper.succeed();
    }

    public static void menu(GameTestHelper helper) {
        var station = place(helper, 1);
        var player = helper.makeMockPlayer(net.minecraft.world.level.GameType.SURVIVAL);
        player.setPos(station.getBlockPos().getCenter());
        var menu = station.createMenu(1, player.getInventory(), player);
        helper.assertTrue(menu.icon(StationMenu.RESULT).is(Items.OAK_PLANKS), "recipe preview");
        menu.clickMenuButton(player, StationMenu.SAVE);
        menu.clickMenuButton(player, StationMenu.CLEAR);
        helper.assertTrue(station.grid.get(0).isEmpty(), "clear pattern");
        menu.clickMenuButton(player, StationMenu.FAVORITES);
        menu.clicked(2 * StationMenu.SIZE + StationMenu.VIEW, 0, net.minecraft.world.inventory.ContainerInput.PICKUP, player);
        menu.clickMenuButton(player, StationMenu.ONCE);
        helper.assertTrue(count(station, Items.OAK_PLANKS) == 4, "reload and craft");
        helper.succeed();
    }

    public static void largeChain(GameTestHelper helper) {
        var station = place(helper, 64);
        var chest = helper.getBlockEntity(POS.east(), ChestBlockEntity.class);
        for (int slot = 1; slot < 16; slot++) chest.setItem(slot, new ItemStack(Items.OAK_LOG, 64));
        station.favorite();
        for (int slot : new int[] { 0, 1, 3, 4 }) station.grid.set(slot, new ItemStack(Items.OAK_PLANKS));
        int done = Engine.craft(station, helper.makeMockPlayer(net.minecraft.world.level.GameType.SURVIVAL), 4096, true);
        helper.assertTrue(done == 1024 && count(station, Items.CRAFTING_TABLE) == 1024, "partial batch after rollback");
        helper.assertTrue(chest.isEmpty() && count(station, Items.OAK_PLANKS) == 0, "all logs consumed exactly once");
        helper.succeed();
    }

    public static void cyclicChain(GameTestHelper helper) {
        var station = place(helper, 0);
        station.grid.set(0, new ItemStack(Items.IRON_BLOCK));
        station.favorite();
        for (int i = 0; i < 9; i++) station.grid.set(i, new ItemStack(Items.IRON_INGOT));
        station.favorite();
        station.buffer.setStackInSlot(0, new ItemStack(Items.IRON_INGOT, 8));
        int done = Engine.craft(station, helper.makeMockPlayer(net.minecraft.world.level.GameType.SURVIVAL), 4096, true);
        helper.assertTrue(done == 0 && count(station, Items.IRON_INGOT) == 8 && count(station, Items.IRON_BLOCK) == 0,
                "packing cycle must leave partial reservations intact");
        helper.succeed();
    }

    public static void exactNbt(GameTestHelper helper) {
        var station = place(helper, 4);
        var tagged = new ItemStack(Items.OAK_LOG, 4);
        tagged.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME, net.minecraft.network.chat.Component.literal("reserved"));
        station.buffer.setStackInSlot(0, tagged);
        var player = helper.makeMockPlayer(net.minecraft.world.level.GameType.SURVIVAL);
        helper.assertTrue(Engine.preview(station, player).materials().size() == 2, "distinct NBT entries");
        helper.assertTrue(Engine.craft(station, player, 4, false) == 4 && ItemStack.matches(station.buffer.getStackInSlot(0), tagged) && (helper.getBlockEntity(POS.east(), ChestBlockEntity.class)).isEmpty(), "exact NBT has priority");
        helper.succeed();
    }

    public static void chain(GameTestHelper helper) {
        var station = place(helper, 1);
        var player = helper.makeMockPlayer(net.minecraft.world.level.GameType.SURVIVAL);
        station.favorite();
        station.grid.set(0, new ItemStack(Items.OAK_PLANKS));
        station.grid.set(3, new ItemStack(Items.OAK_PLANKS));
        station.source = 2;
        station.craft(player, 1, true);
        helper.assertTrue(count(station, Items.STICK) == 0, "history excludes favorite");
        station.source = 1;
        station.craft(player, 1, true);
        helper.assertTrue(count(station, Items.STICK) == 4 && count(station, Items.OAK_PLANKS) == 2, "chain surplus");
        helper.succeed();
    }
}
