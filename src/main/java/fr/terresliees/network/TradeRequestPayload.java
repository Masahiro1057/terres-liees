package fr.terresliees.network;

import fr.terresliees.TerresLiees;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * Client -> server: the player buys ({@code buy}) or sells {@code units} of a resource at the trading post.
 * {@code expectedTotal} is the total the screen showed: if the price changed since, the server refuses.
 */
public record TradeRequestPayload(BlockPos pos, ResourceLocation resource, boolean buy, long units, long expectedTotal)
        implements CustomPacketPayload {
    public static final Type<TradeRequestPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(TerresLiees.MODID, "trade_request"));
    public static final StreamCodec<ByteBuf, TradeRequestPayload> STREAM_CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC, TradeRequestPayload::pos,
            ResourceLocation.STREAM_CODEC, TradeRequestPayload::resource,
            ByteBufCodecs.BOOL, TradeRequestPayload::buy,
            ByteBufCodecs.VAR_LONG, TradeRequestPayload::units,
            ByteBufCodecs.VAR_LONG, TradeRequestPayload::expectedTotal,
            TradeRequestPayload::new);

    @Override
    public Type<TradeRequestPayload> type() {
        return TYPE;
    }
}
