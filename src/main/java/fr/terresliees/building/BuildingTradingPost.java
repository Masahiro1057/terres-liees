package fr.terresliees.building;

import com.ldtteam.blockui.views.BOWindow;
import com.ldtteam.structurize.blueprints.v1.Blueprint;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyView;
import com.minecolonies.core.colony.buildings.AbstractBuilding;
import com.minecolonies.core.colony.buildings.views.AbstractBuildingView;
import fr.terresliees.client.WindowTradingPost;
import fr.terresliees.economy.VillageService;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.server.level.ServerLevel;

/**
 * The trading post, a MineColonies building with levels 1 to 5 and no worker (phase 2, step 11).
 * Its level gives how many merchants it can host (config: tradingPost.merchantsPerLevel); merchants
 * themselves come in phases 3 and 4. The player trading screen comes in step 11b.
 */
public class BuildingTradingPost extends AbstractBuilding {
    /** Blueprint name: the blueprints are tradingpost1 to tradingpost5. */
    public static final String SCHEMATIC_NAME = "tradingpost";

    public BuildingTradingPost(IColony colony, BlockPos pos) {
        super(colony, pos);
    }

    @Override
    public String getSchematicName() {
        return SCHEMATIC_NAME;
    }

    @Override
    public int getMaxBuildingLevel() {
        return TradingPostRules.MAX_LEVEL;
    }

    public int getMerchantCapacity() {
        return TradingPostRules.merchantCapacity(getBuildingLevel());
    }

    /** Sends the merchant capacity to the client, for the building's window (the client has no server config). */
    @Override
    public void serializeToView(RegistryFriendlyByteBuf buf, boolean fullSync) {
        super.serializeToView(buf, fullSync);
        buf.writeVarInt(getMerchantCapacity());
    }

    /** After a build or an upgrade, records the new level and capacity on the village economy. */
    @Override
    public void onUpgradeComplete(Blueprint blueprint, int newLevel) {
        super.onUpgradeComplete(blueprint, newLevel);
        if (getColony().getWorld() instanceof ServerLevel level) {
            VillageService.updateTradingPost(getColony(), VillageService.getOrCreate(level, getColony()));
        }
    }

    /** Client-side copy of the building, shown in its window. */
    public static class View extends AbstractBuildingView {
        private int merchantCapacity;

        public View(IColonyView colony, BlockPos pos) {
            super(colony, pos);
        }

        public int getMerchantCapacity() {
            return merchantCapacity;
        }

        @Override
        public void deserialize(RegistryFriendlyByteBuf buf) {
            super.deserialize(buf);
            merchantCapacity = buf.readVarInt();
        }

        @Override
        public BOWindow getWindow() {
            return new WindowTradingPost(this);
        }
    }
}
