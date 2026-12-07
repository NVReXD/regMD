package com.regmd.network;

import com.regmd.RegMdMod;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * S2C packet notifying the client that authentication succeeded.
 */
public record AuthSuccessPayload(boolean registeredNow) implements CustomPacketPayload {
    public static final Type<AuthSuccessPayload> TYPE =
            new Type<>(Identifier.fromNamespaceAndPath(RegMdMod.MOD_ID, "auth_success"));

    public static final StreamCodec<FriendlyByteBuf, AuthSuccessPayload> STREAM_CODEC =
            StreamCodec.of(
                    (buf, payload) -> buf.writeBoolean(payload.registeredNow),
                    buf -> new AuthSuccessPayload(buf.readBoolean())
            );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
