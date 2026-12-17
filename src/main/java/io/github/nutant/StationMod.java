package io.github.nutant;

import net.minecraft.core.registries.Registries;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;
import net.neoforged.neoforge.common.extensions.IMenuTypeExtension;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.function.Supplier;

@Mod(StationMod.ID)
public final class StationMod {

    public static final String ID = "advancedcraftingstation";
    private static final DeferredRegister<Block> BLOCKS = DeferredRegister.create(Registries.BLOCK, ID);
    private static final DeferredRegister<Item> ITEMS = DeferredRegister.create(Registries.ITEM, ID);
    private static final DeferredRegister<BlockEntityType<?>> ENTITIES = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, ID);
    private static final DeferredRegister<MenuType<?>> MENUS = DeferredRegister.create(Registries.MENU, ID);
    static final Supplier<Block> BLOCK = BLOCKS.register("station", StationBlock::new);
    static final Supplier<Item> ITEM = ITEMS.register("station", () -> new BlockItem(BLOCK.get(), new Item.Properties()));
    static final Supplier<BlockEntityType<StationEntity>> ENTITY = ENTITIES.register("station",
            () -> BlockEntityType.Builder.of(StationEntity::new, BLOCK.get()).build(null));
    public static final Supplier<MenuType<StationMenu>> MENU = MENUS.register("station", () -> IMenuTypeExtension.create(StationMenu::new));

    public StationMod(IEventBus bus, net.neoforged.fml.ModContainer container) {
        container.registerConfig(net.neoforged.fml.config.ModConfig.Type.SERVER, LibraryConfig.SPEC);
        BLOCKS.register(bus);
        ITEMS.register(bus);
        ENTITIES.register(bus);
        MENUS.register(bus);
        bus.addListener(RecipeTransfer::register);
        bus.addListener(this::creativeTab);
    }

    private void creativeTab(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey() == CreativeModeTabs.FUNCTIONAL_BLOCKS) event.accept(ITEM.get());
    }

    @EventBusSubscriber(modid = ID, value = Dist.CLIENT)
    public static final class Client {

        @SubscribeEvent
        public static void setup(RegisterMenuScreensEvent event) {
            event.register(MENU.get(), StationScreen::new);
        }
    }
}
