package io.github.nutant;

import io.github.nutant.api.StationTypes;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.inventory.CraftingContainer;
import net.minecraft.world.item.*;
import net.minecraft.world.level.Level;

import java.util.List;

@net.neoforged.fml.common.EventBusSubscriber(modid = StationMod.ID)
public class UpgradeTests {

    private static final StationGameTests TESTS = new StationGameTests("upgradetests", 100,
            new StationGameTests.Case("library", UpgradeTests::library),
            new StationGameTests.Case("crafting_alternatives", UpgradeTests::craftingAlternatives),
            new StationGameTests.Case("multi_upgrade_chain", UpgradeTests::multiUpgradeChain),
            new StationGameTests.Case("upgrade_menu", UpgradeTests::upgradeMenu),
            new StationGameTests.Case("cutting", UpgradeTests::cutting),
            new StationGameTests.Case("smithing", UpgradeTests::smithing),
            new StationGameTests.Case("addon", UpgradeTests::addon));

    @net.neoforged.bus.api.SubscribeEvent
    public static void registerFunctions(net.neoforged.neoforge.registries.RegisterEvent event) {
        TESTS.registerFunctions(event);
    }

    @net.neoforged.bus.api.SubscribeEvent
    public static void registerTests(net.neoforged.neoforge.event.RegisterGameTestsEvent event) {
        TESTS.registerTests(event);
    }

    private static StationMenu open(GameTestHelper helper) {
        var pos = new BlockPos(1, 1, 1);
        helper.setBlock(pos, StationMod.BLOCK.get());
        var station = helper.getBlockEntity(pos, StationEntity.class);
        var player = helper.makeMockPlayer(net.minecraft.world.level.GameType.SURVIVAL);
        player.setPos(station.getBlockPos().getCenter());
        return station.createMenu(1, player.getInventory(), player);
    }

    public static void library(GameTestHelper h) {
        var menu = open(h);
        var s = menu.station();
        var player = ((net.minecraft.world.entity.player.Inventory) menu.getSlot(StationMenu.SIZE).container).player;
        var grid = net.minecraft.core.NonNullList.withSize(9, ItemStack.EMPTY);
        grid.set(0, new ItemStack(Items.DIRT));
        for (int i = 0; i < 1100; i++) {
            var id = Identifier.fromNamespaceAndPath("example", "fixture_" + i);
            var pattern = new Pattern(grid, new ItemStack(i == 1099 ? Items.DIAMOND : Items.BRICK), StationTypes.CRAFTING, id, false);
            s.favorites.add(pattern);
            if (i < 300) s.history.add(pattern);
        }
        menu.clickMenuButton(player, StationMenu.FAVORITES);
        h.assertTrue(menu.pages() == 31 && menu.wide(StationMenu.USED) == 1100, "library pagination");
        menu.search(player, "@missing");
        h.assertTrue(menu.icon(StationMenu.VIEW).isEmpty(), "filter namespace");
        menu.search(player, "diamond");
        h.assertTrue(menu.icon(StationMenu.VIEW).is(Items.DIAMOND) && menu.icon(StationMenu.VIEW + 1).isEmpty(), "find last pattern");
        menu.clickMenuButton(player, StationMenu.PIN_BASE);
        h.assertTrue(s.favorites.get(0).pinned() && s.favorites.get(0).result().is(Items.DIAMOND), "pin filtered item");
        StationGameTests.restore(h, s, s.saveWithoutMetadata(h.getLevel().registryAccess()));
        h.assertTrue(s.favorites.size() == 1100 && s.favorites.get(0).pinned(), "keep pinned and >1024 records");
        h.assertTrue(s.history.size() == (LibraryConfig.history() == 0 ? 300 : Math.min(300, LibraryConfig.history())), "history retention");
        var bucket = s.favorites.producers(new ItemStack(Items.BRICK));
        h.assertTrue(bucket.size() == 1099 && s.favorites.indexOfPattern(bucket.get(0)) == 1, "rebuild indexes after load");
        s.history.clear();
        s.grid.set(0, new ItemStack(Items.OAK_LOG));
        s.favorites.add(new Pattern(s.grid, new ItemStack(Items.OAK_PLANKS, 4), StationTypes.CRAFTING, null, false));
        s.grid.set(0, new ItemStack(Items.OAK_PLANKS));
        s.grid.set(3, new ItemStack(Items.OAK_PLANKS));
        s.buffer.setStackInSlot(0, new ItemStack(Items.OAK_LOG));
        s.craft(player, 2, true);
        h.assertTrue(s.buffer.getStackInSlot(0).is(Items.STICK) && s.buffer.getStackInSlot(0).getCount() == 8, "chain from end of large library");
        menu.search(player, "");
        menu.clickMenuButton(player, StationMenu.RESET);
        h.assertTrue(s.favorites.size() == 1 && s.favorites.get(0).pinned(), "protect pinned favorites on clear");
        h.assertTrue(!s.favorite(1) && s.favorites.get(0).pinned(), "full favorites retain pinned patterns");
        h.assertTrue(s.favorite(2) && s.favorite(2) && s.favorites.size() == 2, "allow duplicate updates while full");
        menu.search(player, "@minecraft");
        h.assertTrue(menu.icon(StationMenu.VIEW).is(Items.DIAMOND), "namespace search");
        menu.clickMenuButton(player, StationMenu.FILTER);
        h.assertTrue(menu.value(StationMenu.FILTER_TYPE) != 0, "select pattern type");
        h.succeed();
    }

    public static void craftingAlternatives(GameTestHelper h) {
        var menu = open(h);
        var s = menu.station();
        var player = ((net.minecraft.world.entity.player.Inventory) menu.getSlot(StationMenu.SIZE).container).player;
        s.grid.set(0, new ItemStack(Items.DIRT));
        s.grid.set(1, new ItemStack(Items.FEATHER));
        menu.refresh();
        h.assertTrue(menu.value(StationMenu.OUTPUT_COUNT) == 2, "two workbench results");
        var first = Engine.result(s);
        s.favorite();
        menu.clickMenuButton(player, StationMenu.CYCLE_RECIPE);
        var second = Engine.result(s);
        s.favorite();
        h.assertTrue(!first.is(second.getItem()) && s.favorites.size() == 2, "preserve distinct outputs");
        StationGameTests.restore(h, s, s.saveWithoutMetadata(h.getLevel().registryAccess()));
        s.buffer.setStackInSlot(0, new ItemStack(Items.DIRT));
        s.buffer.setStackInSlot(1, new ItemStack(Items.FEATHER));
        s.craft(player, 1, false);
        h.assertTrue(ItemStack.matches(second, s.buffer.getStackInSlot(0)), "craft selected output after reload");
        menu.clickMenuButton(player, StationMenu.FAVORITES);
        menu.clicked(StationMenu.SIZE * 2 + StationMenu.VIEW + 1, 0, net.minecraft.world.inventory.ContainerInput.PICKUP, player);
        h.assertTrue(ItemStack.matches(first, Engine.result(s)), "reload original recipe by id");
        h.succeed();
    }

    public static void multiUpgradeChain(GameTestHelper h) {
        var menu = open(h);
        var s = menu.station();
        var player = ((net.minecraft.world.entity.player.Inventory) menu.getSlot(StationMenu.SIZE).container).player;
        for (int i = 0; i < 2; i++) {
            menu.getSlot(StationMenu.SIZE + i).set(new ItemStack(i == 0 ? Items.STONECUTTER : Items.SMITHING_TABLE));
            menu.quickMoveStack(player, StationMenu.SIZE + i);
        }
        h.assertTrue(s.unlockedTypes().size() == 3, "install both upgrades");
        h.assertTrue(RecipeTransfer.apply(menu, Identifier.fromNamespaceAndPath(StationMod.ID, "test_stone")), "select stone, not andesite");
        s.favorite();
        h.assertTrue(RecipeTransfer.apply(menu, Identifier.fromNamespaceAndPath("minecraft", "stone_slab_from_stone_stonecutting")), "slab pattern");
        s.favorite();
        h.assertTrue(RecipeTransfer.apply(menu, Identifier.fromNamespaceAndPath(StationMod.ID, "test_smith")), "smith pattern");
        StationGameTests.restore(h, s, s.saveWithoutMetadata(h.getLevel().registryAccess()));
        var inputs = List.of(Items.DIRT, Items.FEATHER, Items.PAPER, Items.FLINT);
        for (int i = 0; i < 4; i++) s.buffer.setStackInSlot(i, new ItemStack(inputs.get(i), i < 2 ? 1 : 2));
        var cutter = s.upgrade.extractItem(0, 1, false);
        s.craft(player, 2, true);
        h.assertTrue(s.type.equals(StationTypes.SMITHING) && s.history.isEmpty() && s.buffer.getStackInSlot(2).getCount() == 2, "missing intermediate must roll back");
        s.upgrade.insertItem(3, cutter, false);
        s.craft(player, 2, true);
        h.assertTrue(s.buffer.getStackInSlot(0).is(Items.DIAMOND) && s.buffer.getStackInSlot(0).getCount() == 2, "craft -> stonecut -> smith");
        for (int i = 1; i < 4; i++) h.assertTrue(s.buffer.getStackInSlot(i).isEmpty(), "consume exact inputs");
        h.succeed();
    }

    public static void upgradeMenu(GameTestHelper h) {
        var menu = open(h);
        var s = menu.station();
        var player = menu.getSlot(StationMenu.SIZE).container instanceof net.minecraft.world.entity.player.Inventory inventory ? inventory.player : null;
        h.assertTrue(!menu.clickMenuButton(player, StationMenu.CYCLE_TYPE), "no upgrade");
        menu.setCarried(new ItemStack(Items.STONECUTTER, 2));
        menu.clicked(StationMenu.UPGRADE, 0, net.minecraft.world.inventory.ContainerInput.PICKUP, player);
        h.assertTrue(menu.getCarried().getCount() == 1 && s.upgrade.getStackInSlot(0).getCount() == 1, "single slot insertion");
        menu.clickMenuButton(player, StationMenu.CYCLE_TYPE);
        h.assertTrue(s.type.equals(StationTypes.STONECUTTING), "cycle to stonecutting");
        menu.setCarried(new ItemStack(Items.STONE));
        menu.clicked(StationMenu.SIZE * 2, 0, net.minecraft.world.inventory.ContainerInput.PICKUP, player);
        var first = Engine.result(s);
        menu.clickMenuButton(player, StationMenu.CYCLE_RECIPE);
        h.assertTrue(!ItemStack.matches(first, Engine.result(s)), "next output");
        menu.clickMenuButton(player, StationMenu.SAVE);
        menu.setCarried(ItemStack.EMPTY);
        menu.clicked(StationMenu.UPGRADE, 0, net.minecraft.world.inventory.ContainerInput.PICKUP, player);
        h.assertTrue(s.type.equals(StationTypes.CRAFTING) && menu.getCarried().is(Items.STONECUTTER) && s.favorites.size() == 1, "remove upgrade but preserve favorite");
        h.succeed();
    }

    public static void cutting(GameTestHelper h) {
        var menu = open(h);
        var s = menu.station();
        var id = Identifier.fromNamespaceAndPath("minecraft", "stone_slab_from_stone_stonecutting");
        h.assertTrue(!RecipeTransfer.apply(menu, id), "locked transfer");
        h.assertTrue(!s.upgrade.insertItem(0, new ItemStack(Items.DIRT), false).isEmpty(), "invalid upgrade");
        h.assertTrue(s.upgrade.insertItem(0, new ItemStack(Items.STONECUTTER, 2), false).getCount() == 1, "single upgrade");
        h.assertTrue(RecipeTransfer.apply(menu, id), "stonecutting transfer");
        h.assertTrue(Engine.choices(s).size() > 1 && Engine.result(s).is(Items.STONE_SLAB), "multiple results");
        s.favorite();
        s.recipeId = Engine.choices(s).stream().filter(next -> !next.equals(id)).findFirst().orElseThrow();
        s.favorite();
        h.assertTrue(s.favorites.size() == 2, "same input different output");
        s.recipeId = id;
        s.buffer.setStackInSlot(0, new ItemStack(Items.STONE, 5));
        s.craft(h.makeMockPlayer(net.minecraft.world.level.GameType.SURVIVAL), 5, false);
        h.assertTrue(s.buffer.getStackInSlot(0).is(Items.STONE_SLAB) && s.buffer.getStackInSlot(0).getCount() == 10, "batch slabs");
        var tag = s.saveWithoutMetadata(h.getLevel().registryAccess());
        s.upgrade.extractItem(0, 1, false);
        h.assertTrue(s.type.equals(StationTypes.CRAFTING) && !s.unlocked(StationTypes.STONECUTTING), "lock after removal");
        StationGameTests.restore(h, s, tag);
        h.assertTrue(s.type.equals(StationTypes.STONECUTTING) && id.equals(s.recipeId) && id.equals(s.history.get(0).recipeId()) && s.favorites.size() == 2, "persist selection");
        h.succeed();
    }

    public static void smithing(GameTestHelper h) {
        var menu = open(h);
        var s = menu.station();
        s.upgrade.setStackInSlot(0, new ItemStack(Items.SMITHING_TABLE));
        h.assertTrue(RecipeTransfer.apply(menu, Identifier.fromNamespaceAndPath("minecraft", "netherite_sword_smithing")), "smithing import");
        s.grid.get(1).set(net.minecraft.core.component.DataComponents.CUSTOM_NAME, Component.literal("Smith"));
        s.grid.get(1).setDamageValue(20);
        for (int i = 0; i < 3; i++) s.buffer.setStackInSlot(i, s.grid.get(i).copy());
        s.craft(h.makeMockPlayer(net.minecraft.world.level.GameType.SURVIVAL), 1, false);
        var sword = s.buffer.getStackInSlot(0);
        h.assertTrue(sword.is(Items.NETHERITE_SWORD) && sword.getDamageValue() == 20 && sword.getHoverName().getString().equals("Smith"), "preserve equipment NBT");
        h.assertTrue(s.buffer.getStackInSlot(1).isEmpty() && s.buffer.getStackInSlot(2).isEmpty(), "consume all three inputs");
        h.succeed();
    }

    public static void addon(GameTestHelper h) {
        var id = Identifier.fromNamespaceAndPath("example", "press");
        if (!StationTypes.ids().contains(id)) StationTypes.register(id, Component.literal("Press"), stack -> stack.is(Items.PISTON), (level, grid) -> List.of(new StationTypes.Match() {

            public Identifier id() {
                return id;
            }

            public boolean matches(Level world, CraftingContainer input) {
                return input.getItem(0).is(Items.COBBLESTONE) && input.getItems().stream().filter(i -> !i.isEmpty()).count() == 1;
            }

            public ItemStack assemble(Level world, CraftingContainer input) {
                return new ItemStack(Items.OAK_PLANKS, 2);
            }
        }));
        var s = open(h).station();
        s.upgrade.setStackInSlot(0, new ItemStack(Items.PISTON));
        s.type = id;
        s.grid.set(0, new ItemStack(Items.COBBLESTONE));
        s.favorite();
        s.upgrade.extractItem(0, 1, false);
        s.grid.set(0, new ItemStack(Items.OAK_PLANKS));
        s.grid.set(3, new ItemStack(Items.OAK_PLANKS));
        s.buffer.setStackInSlot(0, new ItemStack(Items.COBBLESTONE));
        var player = h.makeMockPlayer(net.minecraft.world.level.GameType.SURVIVAL);
        s.craft(player, 1, true);
        h.assertTrue(s.buffer.getStackInSlot(0).is(Items.COBBLESTONE), "locked producer cannot run");
        s.upgrade.setStackInSlot(0, new ItemStack(Items.PISTON));
        s.craft(player, 1, true);
        h.assertTrue(s.buffer.getStackInSlot(0).is(Items.STICK), "cross-mode chain");
        h.succeed();
    }
}
