package fr.terresliees.network;

import fr.terresliees.building.TradingPostService;
import fr.terresliees.client.ClientPayloadHandler;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/** Network messages of the mod (phase 2, step 11b: the trading post screen). */
public final class TerresLieesNetwork {
    private static final String VERSION = "1";

    private TerresLieesNetwork() {
    }

    public static void register(IEventBus modEventBus) {
        modEventBus.addListener(TerresLieesNetwork::registerPayloads);
    }

    private static void registerPayloads(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar(VERSION);
        registrar.playToServer(OpenTradingPostPayload.TYPE, OpenTradingPostPayload.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(() -> {
                    if (context.player() instanceof ServerPlayer player) {
                        TradingPostService.sendSnapshot(player, payload.pos(), null, true);
                    }
                }));
        registrar.playToServer(TradeRequestPayload.TYPE, TradeRequestPayload.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(() -> {
                    if (context.player() instanceof ServerPlayer player) {
                        TradingPostService.trade(player, payload);
                    }
                }));
        // The client handler class is only loaded when a snapshot arrives, so dedicated servers never load it.
        registrar.playToClient(TradingPostSnapshotPayload.TYPE, TradingPostSnapshotPayload.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(() -> ClientPayloadHandler.handleSnapshot(payload)));
    }
}
