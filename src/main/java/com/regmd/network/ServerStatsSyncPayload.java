package com.regmd.network;

import com.regmd.RegMdMod;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * S2C packet syncing server TPS and MSPT for the enhanced Tab overlay.
 */
public record ServerStatsSyncPayload(double tps, double mspt) implements CustomPacketPayload {
    public static final Type<ServerStatsSyncPayload> TYPE =
            new Type<>(Identifier.fromNamespaceAndPath(RegMdMod.MOD_ID, "server_stats_sync"));

    public static final StreamCodec<FriendlyByteBuf, ServerStatsSyncPayload> STREAM_CODEC =
            StreamCodec.of(
                    (buf, payload) -> {
                        buf.writeDouble(payload.tps);
                        buf.writeDouble(payload.mspt);
                    },
                    buf -> new ServerStatsSyncPayload(buf.readDouble(), buf.readDouble())
            );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
