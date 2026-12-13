package fr.terresliees.building;

import com.minecolonies.api.colony.buildings.registry.BuildingEntry;
import com.minecolonies.api.items.ItemBlockHut;
import com.minecolonies.api.tileentities.MinecoloniesTileEntities;
import com.minecolonies.apiimp.CommonMinecoloniesAPIImpl;
import fr.terresliees.TerresLiees;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.BlockEntityTypeAddBlocksEvent;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * Registration of the Terres Liees buildings in MineColonies (phase 2, step 11): the hut block and its item,
 * the building entry in MineColonies' building registry, and the hut block added to MineColonies' building
 * block entity type (otherwise the hut could not hold its building data).
 */
public final class ModBuildings {
    public static final DeferredRegister<BuildingEntry> BUILDINGS =
            DeferredRegister.create(CommonMinecoloniesAPIImpl.BUILDINGS, TerresLiees.MODID);

    public static final DeferredBlock<BlockHutTradingPost> TRADING_POST_HUT =
            TerresLiees.BLOCKS.register(BlockHutTradingPost.HUT_NAME, BlockHutTradingPost::new);

    public static final DeferredItem<ItemBlockHut> TRADING_POST_HUT_ITEM =
            TerresLiees.ITEMS.register(BlockHutTradingPost.HUT_NAME, () -> new ItemBlockHut(TRADING_POST_HUT.get(), new Item.Properties()));

    public static final DeferredHolder<BuildingEntry, BuildingEntry> TRADING_POST = BUILDINGS.register(
            BuildingTradingPost.SCHEMATIC_NAME, () -> new BuildingEntry.Builder()
                    .setBuildingBlock(TRADING_POST_HUT.get())
                    .setBuildingProducer(BuildingTradingPost::new)
                    .setBuildingViewProducer(() -> BuildingTradingPost.View::new)
                    .setRegistryName(ResourceLocation.fromNamespaceAndPath(TerresLiees.MODID, BuildingTradingPost.SCHEMATIC_NAME))
                    .createBuildingEntry());

    private ModBuildings() {
    }

    /** Called from the mod constructor. TerresLiees.BLOCKS and ITEMS are registered there too. */
    public static void register(IEventBus modEventBus) {
        BUILDINGS.register(modEventBus);
        modEventBus.addListener(ModBuildings::addHutToBuildingBlockEntity);
    }

    private static void addHutToBuildingBlockEntity(BlockEntityTypeAddBlocksEvent event) {
        event.modify(MinecoloniesTileEntities.BUILDING.get(), TRADING_POST_HUT.get());
    }
}
