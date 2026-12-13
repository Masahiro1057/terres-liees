package fr.terresliees.network;

import fr.terresliees.TerresLiees;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Client -> server: the player asks to open the trade screen of the trading post at {@code pos}. */
public record OpenTradingPostPayload(BlockPos pos) implements CustomPacketPayload {
    public static final Type<OpenTradingPostPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(TerresLiees.MODID, "open_trading_post"));
    public static final StreamCodec<ByteBuf, OpenTradingPostPayload> STREAM_CODEC =
            StreamCodec.composite(BlockPos.STREAM_CODEC, OpenTradingPostPayload::pos, OpenTradingPostPayload::new);

    @Override
    public Type<OpenTradingPostPayload> type() {
        return TYPE;
    }
}
