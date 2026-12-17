package io.github.nutant;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(StationMod.ID)
@PrefixGameTestTemplate(false)
public class StationTests {

    private static final BlockPos POS = new BlockPos(1, 1, 1);

    private static StationEntity place(GameTestHelper helper, int logs) {
        helper.setBlock(POS, StationMod.BLOCK.get());
        helper.setBlock(POS.east(), Blocks.CHEST);
        var chest = (ChestBlockEntity) helper.getBlockEntity(POS.east());
        chest.setItem(0, new ItemStack(Items.OAK_LOG, logs));
        var station = (StationEntity) helper.getBlockEntity(POS);
        station.grid.set(0, new ItemStack(Items.OAK_LOG));
        return station;
    }

    @GameTest(template = "empty")
    public static void browseStorage(GameTestHelper helper) {
        var station = place(helper, 3);
        helper.setBlock(POS.west(), Blocks.CHEST);
        var west = (ChestBlockEntity) helper.getBlockEntity(POS.west());
        west.setItem(0, new ItemStack(Items.OAK_LOG, 7));
        var player = helper.makeMockPlayer();
        player.setPos(net.minecraft.world.phys.Vec3.atCenterOf(station.getBlockPos()));
        var menu = station.createMenu(1, player.getInventory(), player);
        menu.clickMenuButton(player, StationMenu.MATERIALS);
        check(helper, menu.count(StationMenu.VIEW) == 10, "combined stock");
        menu.clickMenuButton(player, StationMenu.BROWSE);
        check(helper, menu.icon(StationMenu.VIEW + 1).is(Items.CHEST), "both chests listed");
        menu.clicked(StationMenu.SIZE * 2 + StationMenu.VIEW, 0, net.minecraft.world.inventory.ClickType.PICKUP, player);
        check(helper, menu.count(StationMenu.VIEW) == 7 && menu.getCarried().isEmpty(), "inspect only west chest");
        west.clearContent();
        menu.refresh();
        check(helper, menu.icon(StationMenu.VIEW).isEmpty(), "refresh empty chest");
        helper.setBlock(POS.west(), Blocks.AIR);
        menu.refresh();
        check(helper, menu.value(StationMenu.MODE) == StationMenu.DIRECTORY, "removed chest closes detail");
        menu.clickMenuButton(player, StationMenu.BROWSE);
        check(helper, menu.count(StationMenu.VIEW) == 3, "return to aggregate");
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

    @GameTest(template = "empty")
    public static void batch(GameTestHelper helper) {
        var station = place(helper, 3);
        var player = helper.makeMockPlayer();
        station.craft(player, 2, false);
        check(helper, count(station, Items.OAK_PLANKS) == 8, "batch yield");
        station.craft(player, -1, false);
        check(helper, count(station, Items.OAK_PLANKS) == 12, "exhausted stock");
        check(helper, ((ChestBlockEntity) helper.getBlockEntity(POS.east())).isEmpty(), "logs consumed");
        var restored = new StationEntity(station.getBlockPos(), station.getBlockState());
        restored.load(station.saveWithoutMetadata());
        check(helper, count(restored, Items.OAK_PLANKS) == 12 && restored.history.size() == 1 && restored.grid.get(0).is(Items.OAK_LOG), "save and restore");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void fluid(GameTestHelper helper) {
        var station = place(helper, 2);
        var player = helper.makeMockPlayer();
        var tank = new net.minecraftforge.fluids.capability.templates.FluidTank(1000);
        tank.setFluid(new net.minecraftforge.fluids.FluidStack(net.minecraft.world.level.material.Fluids.WATER, 1000));
        var pos = helper.absolutePos(POS.west());
        helper.setBlock(POS.west(), Blocks.BARREL);
        helper.getLevel().setBlockEntity(new net.minecraft.world.level.block.entity.BarrelBlockEntity(pos, Blocks.BARREL.defaultBlockState()) {

            @Override
            public <T> net.minecraftforge.common.util.LazyOptional<T> getCapability(
                                                                                    net.minecraftforge.common.capabilities.Capability<T> cap, net.minecraft.core.Direction side) {
                if (cap == net.minecraftforge.fluids.capability.CapabilityFluidHandler.FLUID_HANDLER_CAPABILITY)
                    return net.minecraftforge.common.util.LazyOptional.of(() -> tank).cast();
                return super.getCapability(cap, side);
            }
        });
        station.grid.set(1, new ItemStack(Items.WATER_BUCKET));
        station.fluid = true;
        station.craft(player, 2, false);
        check(helper, tank.isEmpty() && count(station, Items.CLAY_BALL) == 1 && count(station, Items.BUCKET) == 0, "virtual bucket");
        station.buffer.setStackInSlot(5, new ItemStack(Items.WATER_BUCKET));
        station.fluid = false;
        station.craft(player, 1, false);
        check(helper, count(station, Items.CLAY_BALL) == 2 && count(station, Items.BUCKET) == 1, "physical bucket");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void menu(GameTestHelper helper) {
        var station = place(helper, 1);
        var player = helper.makeMockPlayer();
        player.setPos(net.minecraft.world.phys.Vec3.atCenterOf(station.getBlockPos()));
        var menu = station.createMenu(1, player.getInventory(), player);
        check(helper, menu.icon(StationMenu.RESULT).is(Items.OAK_PLANKS), "recipe preview");
        menu.clickMenuButton(player, StationMenu.SAVE);
        menu.clickMenuButton(player, StationMenu.CLEAR);
        check(helper, station.grid.get(0).isEmpty(), "clear pattern");
        menu.clickMenuButton(player, StationMenu.FAVORITES);
        menu.clicked(2 * StationMenu.SIZE + StationMenu.VIEW, 0, net.minecraft.world.inventory.ClickType.PICKUP, player);
        menu.clickMenuButton(player, StationMenu.ONCE);
        check(helper, count(station, Items.OAK_PLANKS) == 4, "reload and craft");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void largeChain(GameTestHelper helper) {
        var station = place(helper, 64);
        var chest = (ChestBlockEntity) helper.getBlockEntity(POS.east());
        for (int slot = 1; slot < 16; slot++) chest.setItem(slot, new ItemStack(Items.OAK_LOG, 64));
        station.favorite();
        for (int slot : new int[] { 0, 1, 3, 4 }) station.grid.set(slot, new ItemStack(Items.OAK_PLANKS));
        int done = Engine.craft(station, helper.makeMockPlayer(), 4096, true);
        check(helper, done == 1024 && count(station, Items.CRAFTING_TABLE) == 1024, "partial batch after rollback");
        check(helper, chest.isEmpty() && count(station, Items.OAK_PLANKS) == 0, "all logs consumed exactly once");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void cyclicChain(GameTestHelper helper) {
        var station = place(helper, 0);
        station.grid.set(0, new ItemStack(Items.IRON_BLOCK));
        station.favorite();
        for (int i = 0; i < 9; i++) station.grid.set(i, new ItemStack(Items.IRON_INGOT));
        station.favorite();
        station.buffer.setStackInSlot(0, new ItemStack(Items.IRON_INGOT, 8));
        int done = Engine.craft(station, helper.makeMockPlayer(), 4096, true);
        check(helper, done == 0 && count(station, Items.IRON_INGOT) == 8 && count(station, Items.IRON_BLOCK) == 0,
                "packing cycle must leave partial reservations intact");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void exactNbt(GameTestHelper helper) {
        var station = place(helper, 4);
        var tagged = new ItemStack(Items.OAK_LOG, 4);
        tagged.getOrCreateTag().putString("variant", "reserved");
        station.buffer.setStackInSlot(0, tagged);
        var player = helper.makeMockPlayer();
        check(helper, Engine.preview(station, player).materials().size() == 2, "distinct NBT entries");
        check(helper, Engine.craft(station, player, 4, false) == 4 && ItemStack.matches(station.buffer.getStackInSlot(0), tagged) && ((ChestBlockEntity) helper.getBlockEntity(POS.east())).isEmpty(), "exact NBT has priority");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void chain(GameTestHelper helper) {
        var station = place(helper, 1);
        var player = helper.makeMockPlayer();
        station.favorite();
        station.grid.set(0, new ItemStack(Items.OAK_PLANKS));
        station.grid.set(3, new ItemStack(Items.OAK_PLANKS));
        station.source = 2;
        station.craft(player, 1, true);
        check(helper, count(station, Items.STICK) == 0, "history excludes favorite");
        station.source = 1;
        station.craft(player, 1, true);
        check(helper, count(station, Items.STICK) == 4 && count(station, Items.OAK_PLANKS) == 2, "chain surplus");
        helper.succeed();
    }

    private static void check(GameTestHelper h, boolean valid, String message) {
        if (!valid) h.fail(message);
    }
}
