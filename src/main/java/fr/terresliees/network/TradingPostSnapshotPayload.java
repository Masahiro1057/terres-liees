package fr.terresliees.network;

import fr.terresliees.TerresLiees;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.List;

/**
 * Server -> client: everything the trade screen shows, computed by the server (the client has no economy data
 * and may not have the server's config). Sent when the screen opens and after each trade.
 *
 * @param message result of the last trade, or empty
 * @param open    true to open the screen, false to only refresh it if it is open
 */
public record TradingPostSnapshotPayload(BlockPos pos, String villageName, long credit, long emeraldsHeld,
                                         int emeraldValue, int lotSize, List<Row> rows, Component message,
                                         boolean open) implements CustomPacketPayload {

    /**
     * One resource of the screen.
     *
     * @param buyUnitPrices  unit price of each lot the player can buy, up to {@code maxBuy} units
     * @param sellUnitPrices unit price of each lot the player can sell, up to {@code maxSell} units
     */
    public record Row(ResourceLocation resource, long stock, long held, long maxBuy, long maxSell,
                      List<Long> buyUnitPrices, List<Long> sellUnitPrices) {
        private static final StreamCodec<ByteBuf, List<Long>> PRICES =
                ByteBufCodecs.VAR_LONG.apply(ByteBufCodecs.<ByteBuf, Long>list());

        static final StreamCodec<RegistryFriendlyByteBuf, Row> STREAM_CODEC = StreamCodec.of(
                (buf, row) -> {
                    ResourceLocation.STREAM_CODEC.encode(buf, row.resource());
                    buf.writeVarLong(row.stock());
                    buf.writeVarLong(row.held());
                    buf.writeVarLong(row.maxBuy());
                    buf.writeVarLong(row.maxSell());
                    PRICES.encode(buf, row.buyUnitPrices());
                    PRICES.encode(buf, row.sellUnitPrices());
                },
                buf -> new Row(ResourceLocation.STREAM_CODEC.decode(buf), buf.readVarLong(), buf.readVarLong(),
                        buf.readVarLong(), buf.readVarLong(), PRICES.decode(buf), PRICES.decode(buf)));
    }

    public static final Type<TradingPostSnapshotPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(TerresLiees.MODID, "trading_post_snapshot"));

    private static final StreamCodec<RegistryFriendlyByteBuf, List<Row>> ROWS = Row.STREAM_CODEC.apply(ByteBufCodecs.list());

    public static final StreamCodec<RegistryFriendlyByteBuf, TradingPostSnapshotPayload> STREAM_CODEC = StreamCodec.of(
            (buf, snapshot) -> {
                BlockPos.STREAM_CODEC.encode(buf, snapshot.pos());
                buf.writeUtf(snapshot.villageName());
                buf.writeVarLong(snapshot.credit());
                buf.writeVarLong(snapshot.emeraldsHeld());
                buf.writeVarInt(snapshot.emeraldValue());
                buf.writeVarInt(snapshot.lotSize());
                ROWS.encode(buf, snapshot.rows());
                ComponentSerialization.TRUSTED_STREAM_CODEC.encode(buf, snapshot.message());
                buf.writeBoolean(snapshot.open());
            },
            buf -> new TradingPostSnapshotPayload(BlockPos.STREAM_CODEC.decode(buf), buf.readUtf(), buf.readVarLong(),
                    buf.readVarLong(), buf.readVarInt(), buf.readVarInt(), ROWS.decode(buf),
                    ComponentSerialization.TRUSTED_STREAM_CODEC.decode(buf), buf.readBoolean()));

    @Override
    public Type<TradingPostSnapshotPayload> type() {
        return TYPE;
    }
}
