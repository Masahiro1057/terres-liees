package fr.terresliees.client;

import com.ldtteam.blockui.BOScreen;
import fr.terresliees.network.TradingPostSnapshotPayload;
import net.minecraft.client.Minecraft;

/** Client side of the mod's network messages. Client only: loaded only when a message arrives on a client. */
public final class ClientPayloadHandler {

    private ClientPayloadHandler() {
    }

    /**
     * Fills in or refreshes the trade screen if it is open on the same trading post. The screen opens itself
     * (empty, "Loading...") when the player clicks "Trade", and asks for this data; if the player closed it in the
     * meantime, the data is simply ignored instead of reopening the screen.
     */
    public static void handleSnapshot(TradingPostSnapshotPayload snapshot) {
        if (Minecraft.getInstance().screen instanceof BOScreen screen
                && screen.getWindow() instanceof WindowTrade window
                && window.getPos().equals(snapshot.pos())) {
            window.update(snapshot);
        }
    }
}
