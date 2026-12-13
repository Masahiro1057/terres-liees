package fr.terresliees.client;

import com.ldtteam.blockui.controls.Text;
import com.minecolonies.core.client.gui.AbstractBuildingMainWindow;
import fr.terresliees.TerresLiees;
import fr.terresliees.building.BuildingTradingPost;
import fr.terresliees.network.OpenTradingPostPayload;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Window of the trading post (phase 2, step 11a): MineColonies' standard building window (name, build and
 * upgrade, inventory) plus the line "Merchants: X" and a "Trade" button that opens {@link WindowTrade}. Client only.
 */
public class WindowTradingPost extends AbstractBuildingMainWindow<BuildingTradingPost.View> {
    private static final ResourceLocation LAYOUT =
            ResourceLocation.fromNamespaceAndPath(TerresLiees.MODID, "gui/windowtradingpost.xml");

    private final BuildingTradingPost.View tradingPost;

    public WindowTradingPost(BuildingTradingPost.View building) {
        super(building, LAYOUT);
        this.tradingPost = building;
        // Asks the server for the trade screen: it checks the trading post and sends the market data.
        registerButton("trade", () -> PacketDistributor.sendToServer(new OpenTradingPostPayload(building.getID())));
    }

    @Override
    public void onOpened() {
        super.onOpened();
        findPaneOfTypeByID("merchants", Text.class).setText(
                Component.translatable("terresliees.gui.tradingpost.merchants", tradingPost.getMerchantCapacity()));
    }
}
