package io.github.nutant;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Items;

@net.neoforged.fml.common.EventBusSubscriber(modid = StationMod.ID)
public class TransferTests {

    private static final StationGameTests TESTS = new StationGameTests("transfertests", 100,
            new StationGameTests.Case("import_patterns", TransferTests::importPatterns));

    @net.neoforged.bus.api.SubscribeEvent
    public static void registerFunctions(net.neoforged.neoforge.registries.RegisterEvent event) {
        TESTS.registerFunctions(event);
    }

    @net.neoforged.bus.api.SubscribeEvent
    public static void registerTests(net.neoforged.neoforge.event.RegisterGameTestsEvent event) {
        TESTS.registerTests(event);
    }

    public static void importPatterns(GameTestHelper helper) {
        var pos = new BlockPos(1, 1, 1);
        helper.setBlock(pos, StationMod.BLOCK.get());
        var station = helper.getBlockEntity(pos, StationEntity.class);
        var player = helper.makeMockPlayer(net.minecraft.world.level.GameType.SURVIVAL);
        player.setPos(station.getBlockPos().getCenter());
        var menu = station.createMenu(1, player.getInventory(), player);
        helper.assertTrue(RecipeTransfer.apply(menu, Identifier.fromNamespaceAndPath("minecraft", "stick")), "load narrow shaped recipe");
        helper.assertTrue(!station.grid.get(3).isEmpty() && station.grid.get(1).isEmpty() && Engine.result(station).is(Items.STICK), "respect shaped width");
        helper.assertTrue(!RecipeTransfer.apply(menu, Identifier.fromNamespaceAndPath(StationMod.ID, "missing")) && Engine.result(station).is(Items.STICK), "unknown recipe must preserve pattern");
        helper.assertTrue(RecipeTransfer.apply(menu, Identifier.fromNamespaceAndPath(StationMod.ID, "test_water")) && Engine.result(station).is(Items.CLAY_BALL), "load shapeless recipe");
        helper.assertTrue(RecipeTransfer.apply(menu, Identifier.fromNamespaceAndPath(StationMod.ID, "station")) && Engine.result(station).is(StationMod.ITEM.get()), "station recipe");
        helper.assertTrue(station.history.isEmpty() && station.buffer.getStackInSlot(0).isEmpty(), "ghost only");
        helper.succeed();
    }
}
