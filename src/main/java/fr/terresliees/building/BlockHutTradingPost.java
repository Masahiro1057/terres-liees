package fr.terresliees.building;

import com.minecolonies.api.blocks.AbstractBlockHut;
import com.minecolonies.api.colony.buildings.registry.BuildingEntry;
import fr.terresliees.TerresLiees;
import net.minecraft.resources.ResourceLocation;

/**
 * Hut block of the trading post (phase 2, step 11). Placing it with MineColonies' build tool creates the building;
 * the builder then builds and upgrades it from the blueprints of the "Terres Liees" style.
 */
public class BlockHutTradingPost extends AbstractBlockHut<BlockHutTradingPost> {
    public static final String HUT_NAME = "blockhuttradingpost";

    @Override
    public String getHutName() {
        return HUT_NAME;
    }

    @Override
    public BuildingEntry getBuildingEntry() {
        return ModBuildings.TRADING_POST.get();
    }

    /** MineColonies would put the hut in its own namespace: ours lives in terresliees. */
    @Override
    public ResourceLocation getRegistryName() {
        return ResourceLocation.fromNamespaceAndPath(TerresLiees.MODID, HUT_NAME);
    }
}
