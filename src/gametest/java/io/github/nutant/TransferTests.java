package io.github.nutant;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Items;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(StationMod.ID)
@PrefixGameTestTemplate(false)
public class TransferTests {

    @GameTest(template = "empty")
    public static void importPatterns(GameTestHelper helper) {
        var pos = new BlockPos(1, 1, 1);
        helper.setBlock(pos, StationMod.BLOCK.get());
        var station = (StationEntity) helper.getBlockEntity(pos);
        var player = helper.makeMockPlayer();
        player.setPos(net.minecraft.world.phys.Vec3.atCenterOf(station.getBlockPos()));
        var menu = station.createMenu(1, player.getInventory(), player);
        check(helper, RecipeTransfer.apply(menu, new ResourceLocation("minecraft", "stick")), "load narrow shaped recipe");
        check(helper, !station.grid.get(3).isEmpty() && station.grid.get(1).isEmpty() && Engine.result(station).is(Items.STICK), "respect shaped width");
        check(helper, !RecipeTransfer.apply(menu, new ResourceLocation(StationMod.ID, "missing")) && Engine.result(station).is(Items.STICK), "unknown recipe must preserve pattern");
        check(helper, RecipeTransfer.apply(menu, new ResourceLocation(StationMod.ID, "test_water")) && Engine.result(station).is(Items.CLAY_BALL), "load shapeless recipe");
        check(helper, RecipeTransfer.apply(menu, new ResourceLocation(StationMod.ID, "station")) && Engine.result(station).is(StationMod.ITEM.get()), "station recipe");
        check(helper, station.history.isEmpty() && station.buffer.getStackInSlot(0).isEmpty(), "ghost only");
        helper.succeed();
    }

    private static void check(GameTestHelper h, boolean valid, String message) {
        if (!valid) h.fail(message);
    }
}
