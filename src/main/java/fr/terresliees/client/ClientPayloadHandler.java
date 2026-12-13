package fr.terresliees.client;

import com.ldtteam.blockui.BOScreen;
import fr.terresliees.network.TradingPostSnapshotPayload;
import net.minecraft.client.Minecraft;

/** Client side of the mod's network messages. Client only: loaded only when a message arrives on a client. */
public final class ClientPayloadHandler {

    private ClientPayloadHandler() {
    }

    /** Opens the trade screen, or refreshes it if it is already open on the same trading post. */
    public static void handleSnapshot(TradingPostSnapshotPayload snapshot) {
        if (Minecraft.getInstance().screen instanceof BOScreen screen
                && screen.getWindow() instanceof WindowTrade window
                && window.getPos().equals(snapshot.pos())) {
            window.update(snapshot);
        } else if (snapshot.open()) {
            new WindowTrade(snapshot).open();
        }
    }
}
